package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedLimitLogicTest {
    @Test
    fun bothUnlimitedStaysUnlimited() {
        assertEquals(0, effectiveSpeedLimit(0, 0))
    }

    @Test
    fun onlyOneLimitSetApplies() {
        assertEquals(1000, effectiveSpeedLimit(1000, 0))
        assertEquals(500, effectiveSpeedLimit(0, 500))
    }

    @Test
    fun smallerLimitWins() {
        assertEquals(500, effectiveSpeedLimit(1000, 500))
        assertEquals(500, effectiveSpeedLimit(500, 1000))
        assertEquals(700, effectiveSpeedLimit(700, 700))
    }

    @Test
    fun negativeLimitsCountAsZero() {
        assertEquals(0, effectiveSpeedLimit(-1, -1))
        assertEquals(500, effectiveSpeedLimit(-100, 500))
        assertEquals(1000, effectiveSpeedLimit(1000, -100))
    }

    @Test
    fun bytesForWholeAndPartSeconds() {
        assertEquals(1000, bytesAllowedForInterval(1000, 1000))
        assertEquals(2000, bytesAllowedForInterval(1000, 2000))
        assertEquals(500, bytesAllowedForInterval(1000, 500))
        assertEquals(1500, bytesAllowedForInterval(1000, 1500))
        assertEquals(100_000, bytesAllowedForInterval(1_000_000, 100))
        assertEquals(1, bytesAllowedForInterval(1000, 1))
    }

    @Test
    fun unlimitedLimitAllowsEverything() {
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(0, 1000))
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(0, 1))
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(-5, 1000))
    }

    @Test
    fun nonPositiveIntervalAllowsNothing() {
        assertEquals(0, bytesAllowedForInterval(1000, 0))
        assertEquals(0, bytesAllowedForInterval(1000, -100))
    }

    @Test
    fun hugeValuesSaturateInsteadOfOverflowing() {
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(Long.MAX_VALUE, 1000))
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(Long.MAX_VALUE, 60_000))
        assertEquals(Long.MAX_VALUE, bytesAllowedForInterval(1_000_000_000_000L, Long.MAX_VALUE))
    }
}
