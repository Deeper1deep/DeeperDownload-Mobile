package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryLogicTest {
    @Test
    fun delayDoublesEachAttempt() {
        assertEquals(2000, nextRetryDelayMs(0))
        assertEquals(4000, nextRetryDelayMs(1))
        assertEquals(8000, nextRetryDelayMs(2))
        assertEquals(16000, nextRetryDelayMs(3))
        assertEquals(32000, nextRetryDelayMs(4))
    }

    @Test
    fun delayIsCappedAtMax() {
        assertEquals(60000, nextRetryDelayMs(5))
        assertEquals(60000, nextRetryDelayMs(10))
        assertEquals(60000, nextRetryDelayMs(100))
    }

    @Test
    fun delayNeverOverflowsForHugeAttempts() {
        assertEquals(60000, nextRetryDelayMs(Int.MAX_VALUE))
        assertEquals(
            Long.MAX_VALUE,
            nextRetryDelayMs(Int.MAX_VALUE, baseMs = 1, maxMs = Long.MAX_VALUE),
        )
    }

    @Test
    fun negativeAttemptCountsAsZero() {
        assertEquals(2000, nextRetryDelayMs(-1))
        assertEquals(2000, nextRetryDelayMs(-100))
    }

    @Test
    fun customBaseAndMax() {
        assertEquals(1000, nextRetryDelayMs(0, baseMs = 1000, maxMs = 5000))
        assertEquals(4000, nextRetryDelayMs(2, baseMs = 1000, maxMs = 5000))
        assertEquals(5000, nextRetryDelayMs(3, baseMs = 1000, maxMs = 5000))
        // A base above the cap is capped immediately.
        assertEquals(5000, nextRetryDelayMs(0, baseMs = 9000, maxMs = 5000))
    }

    @Test
    fun retriesNetworkErrorsAndRetryableStatuses() {
        assertTrue(shouldRetry(null, attempt = 0, maxAttempts = 3))
        assertTrue(shouldRetry(408, attempt = 0, maxAttempts = 3))
        assertTrue(shouldRetry(429, attempt = 0, maxAttempts = 3))
        assertTrue(shouldRetry(500, attempt = 0, maxAttempts = 3))
        assertTrue(shouldRetry(503, attempt = 0, maxAttempts = 3))
        assertTrue(shouldRetry(599, attempt = 0, maxAttempts = 3))
    }

    @Test
    fun neverRetriesDeadLinksOrOther4xx() {
        for (status in listOf(403, 404, 410, 400, 401, 405, 416, 451)) {
            assertFalse("status $status", shouldRetry(status, attempt = 0, maxAttempts = 3))
        }
    }

    @Test
    fun neverRetriesSuccessRedirectOrOutOfRangeStatuses() {
        for (status in listOf(200, 204, 301, 302, 0, -1, 600, 999)) {
            assertFalse("status $status", shouldRetry(status, attempt = 0, maxAttempts = 3))
        }
    }

    @Test
    fun stopsOnceAttemptsAreUsedUp() {
        assertTrue(shouldRetry(500, attempt = 2, maxAttempts = 3))
        assertFalse(shouldRetry(500, attempt = 3, maxAttempts = 3))
        assertFalse(shouldRetry(null, attempt = 3, maxAttempts = 3))
        assertFalse(shouldRetry(429, attempt = 10, maxAttempts = 3))
        assertFalse(shouldRetry(500, attempt = 0, maxAttempts = 0))
    }
}
