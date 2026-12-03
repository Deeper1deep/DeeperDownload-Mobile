package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleLogicTest {
    // A fixed "now": 2026-12-03T12:00:00Z. All times are epoch milliseconds.
    private val now = 1_796_299_200_000L
    private val hour = 3_600_000L

    @Test
    fun pastTimeStartsNow() {
        assertEquals(now, nextRunTime(now, now - hour, wifiOnly = false, isWifi = false))
        assertEquals(now, nextRunTime(now, now - 24 * hour, wifiOnly = false, isWifi = true))
    }

    @Test
    fun exactlyNowStartsNow() {
        assertEquals(now, nextRunTime(now, now, wifiOnly = false, isWifi = false))
    }

    @Test
    fun futureTimeStartsAtTheScheduledTime() {
        assertEquals(now + hour, nextRunTime(now, now + hour, wifiOnly = false, isWifi = false))
        assertEquals(now + 24 * hour, nextRunTime(now, now + 24 * hour, wifiOnly = false, isWifi = true))
    }

    @Test
    fun wifiOnlyWithWifiBehavesLikeNormal() {
        assertEquals(now, nextRunTime(now, now - hour, wifiOnly = true, isWifi = true))
        assertEquals(now + hour, nextRunTime(now, now + hour, wifiOnly = true, isWifi = true))
    }

    @Test
    fun wifiOnlyWithoutWifiHasNoStartTime() {
        // Due or overdue, but on mobile data: must wait for Wi-Fi.
        assertNull(nextRunTime(now, now - hour, wifiOnly = true, isWifi = false))
        assertNull(nextRunTime(now, now, wifiOnly = true, isWifi = false))
        // Even a future time cannot be promised: Wi-Fi may not be there either.
        assertNull(nextRunTime(now, now + hour, wifiOnly = true, isWifi = false))
    }

    @Test
    fun notWifiOnlyIgnoresTheNetworkKind() {
        assertEquals(now, nextRunTime(now, now - hour, wifiOnly = false, isWifi = false))
        assertEquals(now, nextRunTime(now, now - hour, wifiOnly = false, isWifi = true))
    }
}
