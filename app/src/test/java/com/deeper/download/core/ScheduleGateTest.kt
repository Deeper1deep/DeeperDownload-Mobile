package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleGateTest {
    private val thu08 = 1796284800000L // Thu 2026-12-03 08:00 UTC
    private val hour = 3_600_000L
    private val workHours = DownloadSchedule(9 * 60, 17 * 60)

    @Test
    fun noScheduleAlwaysRuns() {
        assertEquals(ScheduleVerdict.Run, evaluateSchedule(null, wifiOnly = true, epochMs = thu08, utcOffsetMinutes = 0, onWifi = false))
    }

    @Test
    fun insideTheWindowRuns() {
        assertEquals(ScheduleVerdict.Run, evaluateSchedule(workHours, false, thu08 + 2 * hour, 0, onWifi = false))
    }

    @Test
    fun outsideTheWindowWaitsForTheNextStart() {
        assertEquals(ScheduleVerdict.WaitForClock(thu08 + hour), evaluateSchedule(workHours, false, thu08, 0, onWifi = true))
    }

    @Test
    fun deviceOffsetShiftsTheWindow() {
        // 08:00 UTC is 09:00 at UTC+1, so the window is open there.
        assertEquals(ScheduleVerdict.Run, evaluateSchedule(workHours, false, thu08, 60, onWifi = false))
    }

    @Test
    fun aScheduleWithNoDaysWaitsForever() {
        assertEquals(ScheduleVerdict.WaitForClock(null), evaluateSchedule(workHours.copy(days = emptySet()), false, thu08, 0, onWifi = true))
    }

    @Test
    fun theGlobalWifiSettingGatesTheWindow() {
        val inside = thu08 + 2 * hour
        assertEquals(ScheduleVerdict.WaitForWifi, evaluateSchedule(workHours, true, inside, 0, onWifi = false))
        assertEquals(ScheduleVerdict.Run, evaluateSchedule(workHours, true, inside, 0, onWifi = true))
    }

    @Test
    fun theSchedulesOwnWifiFlagIsIgnored() {
        assertEquals(ScheduleVerdict.Run, evaluateSchedule(workHours.copy(wifiOnly = true), false, thu08 + 2 * hour, 0, onWifi = false))
    }

    @Test
    fun theClockOutranksWifiOutsideTheWindow() {
        assertEquals(ScheduleVerdict.WaitForClock(thu08 + hour), evaluateSchedule(workHours, true, thu08, 0, onWifi = false))
    }

    @Test
    fun daysRoundTripThroughTheMask() {
        val some = setOf(ScheduleDay.MONDAY, ScheduleDay.THURSDAY, ScheduleDay.SUNDAY)
        assertEquals(some, scheduleDaysFromMask(scheduleDaysToMask(some)))
        assertEquals(ScheduleDay.entries.toSet(), scheduleDaysFromMask(scheduleDaysToMask(ScheduleDay.entries.toSet())))
        assertEquals(emptySet<ScheduleDay>(), scheduleDaysFromMask(0))
        assertEquals(127, scheduleDaysToMask(ScheduleDay.entries.toSet()))
        assertEquals(ScheduleDay.entries.toSet(), scheduleDaysFromMask(-1))
    }
}
