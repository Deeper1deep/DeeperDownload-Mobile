package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSchedulerTest {

    // 2026-12-03 is a Thursday, 2026-12-05 a Saturday, 2026-12-07 a Monday (all UTC).
    private val thu10 = 1796292000000L  // Thu 10:00 UTC
    private val thu08 = 1796284800000L  // Thu 08:00 UTC
    private val thu1630 = 1796315400000L // Thu 16:30 UTC
    private val thu21 = 1796331600000L  // Thu 21:00 UTC
    private val thu2330 = 1796340600000L // Thu 23:30 UTC
    private val fri02 = 1796349600000L  // Fri 02:00 UTC
    private val fri0530 = 1796362200000L // Fri 05:30 UTC
    private val fri07 = 1796367600000L  // Fri 07:00 UTC
    private val sat10 = 1796464800000L  // Sat 10:00 UTC
    private val mon0830 = 1796632200000L // Mon 08:30 UTC

    private val workHours = DownloadSchedule(9 * 60, 17 * 60)

    @Test
    fun insideAndOutsideASimpleWindow() {
        assertTrue(shouldRun(workHours, thu10, 0, onWifi = false))
        assertFalse(shouldRun(workHours, thu08, 0, onWifi = false))
        assertFalse(shouldRun(workHours, thu1630 + 31 * 60000, 0, onWifi = false)) // 17:01
    }

    @Test
    fun windowBoundariesStartInclusiveEndExclusive() {
        val nineAm = thu08 + 3600000L
        assertTrue(shouldRun(workHours, nineAm, 0, onWifi = false))
        val fivePm = nineAm + 8 * 3600000L
        assertFalse(shouldRun(workHours, fivePm, 0, onWifi = false))
        assertTrue(shouldRun(workHours, fivePm - 60000, 0, onWifi = false))
    }

    @Test
    fun windowCrossingMidnight() {
        val night = DownloadSchedule(22 * 60, 6 * 60)
        assertTrue(shouldRun(night, thu2330, 0, onWifi = false)) // before midnight
        assertTrue(shouldRun(night, fri02, 0, onWifi = false))   // after midnight, same window
        assertTrue(shouldRun(night, fri0530, 0, onWifi = false))
        assertFalse(shouldRun(night, fri07, 0, onWifi = false))  // window ended at 06:00
        assertFalse(shouldRun(night, thu21, 0, onWifi = false))  // not yet started
    }

    @Test
    fun crossingWindowBelongsToItsStartDay() {
        val fridayNight = DownloadSchedule(22 * 60, 6 * 60, days = setOf(ScheduleDay.FRIDAY))
        assertTrue(shouldRun(fridayNight, fri02 + 24 * 3600000L, 0, onWifi = false)) // Sat 02:00, Friday's window
        assertFalse(shouldRun(fridayNight, fri02, 0, onWifi = false))                // Fri 02:00 is Thursday's window
        assertTrue(shouldRun(fridayNight, fri02 + 20 * 3600000L, 0, onWifi = false)) // Fri 22:00, Friday's window opens
        assertFalse(shouldRun(fridayNight, fri02 + 44 * 3600000L, 0, onWifi = false)) // Sat 22:00 is Saturday's, not allowed
    }

    @Test
    fun dayFilterExcludesWeekends() {
        val weekdays = DownloadSchedule(
            9 * 60, 17 * 60,
            days = setOf(ScheduleDay.MONDAY, ScheduleDay.TUESDAY, ScheduleDay.WEDNESDAY, ScheduleDay.THURSDAY, ScheduleDay.FRIDAY),
        )
        assertTrue(shouldRun(weekdays, thu10, 0, onWifi = false))
        assertFalse(shouldRun(weekdays, sat10, 0, onWifi = false))
    }

    @Test
    fun wifiOnlyGate() {
        val wifi = DownloadSchedule(9 * 60, 17 * 60, wifiOnly = true)
        assertFalse(shouldRun(wifi, thu10, 0, onWifi = false))
        assertTrue(shouldRun(wifi, thu10, 0, onWifi = true))
        assertTrue(shouldRun(workHours, thu10, 0, onWifi = false)) // no flag: network type does not matter
    }

    @Test
    fun noEndRunsUntilMidnight() {
        val fromNine = DownloadSchedule(9 * 60, null)
        assertTrue(shouldRun(fromNine, thu2330, 0, onWifi = false))
        assertFalse(shouldRun(fromNine, fri02, 0, onWifi = false))
    }

    @Test
    fun timezoneOffsetShiftsTheWindow() {
        // Thu 10:00 UTC is 12:00 in Cairo (UTC+2) and 05:00 in New York (UTC-5).
        assertTrue(shouldRun(workHours, thu10, 120, onWifi = false))
        assertFalse(shouldRun(workHours, thu10, -300, onWifi = false))
        // And the same local time in another zone is a different moment entirely.
        assertEquals(thu10, nextStart(workHours, thu10, 120)) // already inside in Cairo
    }

    @Test
    fun nextStartCases() {
        // Before today's window: today at 09:00.
        assertEquals(thu08 + 3600000L, nextStart(workHours, thu08, 0))
        // Inside the window: now.
        assertEquals(thu10, nextStart(workHours, thu10, 0))
        // After today's window: tomorrow at 09:00.
        assertEquals(thu08 + 3600000L + 86400000L, nextStart(workHours, thu08 + 10 * 3600000L, 0))
    }

    @Test
    fun nextStartSkipsDisallowedDays() {
        val mondays = DownloadSchedule(9 * 60, 17 * 60, days = setOf(ScheduleDay.MONDAY))
        // Thursday morning → next Monday 09:00 (2026-12-07 09:00 UTC).
        assertEquals(mon0830 + 1800000L, nextStart(mondays, thu08, 0))
    }

    @Test
    fun nextStartNullWhenNoDaysAllowed() {
        val never = DownloadSchedule(9 * 60, 17 * 60, days = emptySet())
        assertNull(nextStart(never, thu08, 0))
        assertFalse(shouldRun(never, thu10, 0, onWifi = true))
    }
}
