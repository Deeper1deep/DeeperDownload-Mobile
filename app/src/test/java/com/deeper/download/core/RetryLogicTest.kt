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

class RetryAfterAndJitterTest {
    private val now = 1_445_412_480_000L // Wed, 21 Oct 2015 07:28:00 GMT

    @Test
    fun retryAfterSeconds() {
        assertEquals(5000L, parseRetryAfterMs("5", now))
        assertEquals(0L, parseRetryAfterMs("0", now))
        assertEquals(7000L, parseRetryAfterMs("  7 ", now))
    }

    @Test
    fun retryAfterIsCapped() {
        assertEquals(MAX_RETRY_AFTER_MS, parseRetryAfterMs("3600", now))
        assertEquals(MAX_RETRY_AFTER_MS, parseRetryAfterMs(Long.MAX_VALUE.toString(), now))
    }

    @Test
    fun retryAfterHttpDate() {
        assertEquals(30_000L, parseRetryAfterMs("Wed, 21 Oct 2015 07:28:30 GMT", now))
        assertEquals(0L, parseRetryAfterMs("Wed, 21 Oct 2015 07:00:00 GMT", now))
        assertEquals(MAX_RETRY_AFTER_MS, parseRetryAfterMs("Thu, 22 Oct 2015 07:28:00 GMT", now))
    }

    @Test
    fun retryAfterGarbageIsIgnored() {
        assertEquals(null, parseRetryAfterMs(null, now))
        assertEquals(null, parseRetryAfterMs("", now))
        assertEquals(null, parseRetryAfterMs("soon", now))
        assertEquals(null, parseRetryAfterMs("-5", now))
    }

    @Test
    fun serverWaitBeatsBackoff() {
        assertEquals(9000L, retryDelayMs(0, 9000L, 0.5))
        assertEquals(MAX_RETRY_AFTER_MS, retryDelayMs(0, 10_000_000L, 0.0))
        assertEquals(0L, retryDelayMs(3, 0L, 0.9))
    }

    @Test
    fun jitterStaysBetweenHalfAndFullBackoff() {
        for (attempt in 0..8) {
            val full = nextRetryDelayMs(attempt)
            assertEquals(full / 2, retryDelayMs(attempt, null, 0.0))
            val high = retryDelayMs(attempt, null, 0.999999)
            assertTrue(high in (full / 2)..full)
            assertTrue(high >= retryDelayMs(attempt, null, 0.3))
        }
    }

    @Test
    fun jitterGrowsWithAttemptAndHonoursCap() {
        assertTrue(retryDelayMs(1, null, 0.5) > retryDelayMs(0, null, 0.5))
        assertTrue(retryDelayMs(50, null, 1.0) <= 60_000L)
    }

    @Test
    fun onlyThrottleAndServerErrorsRetryAndOnlyUpToTheCap() {
        assertTrue(shouldRetry(429, 0, 4))
        assertTrue(shouldRetry(503, 3, 4))
        assertFalse(shouldRetry(503, 4, 4))
        for (code in listOf(400, 401, 403, 404, 410, 416)) assertFalse(shouldRetry(code, 0, 4))
    }

    @Test
    fun a416OnAResumeRestartsTheDownloadOnlyOnce() {
        assertEquals(true, shouldRestartOn416(416, downloadedBytes = 500, alreadyRestarted = false))
        assertEquals(false, shouldRestartOn416(416, downloadedBytes = 500, alreadyRestarted = true))
        assertEquals(false, shouldRestartOn416(416, downloadedBytes = 0, alreadyRestarted = false))
        assertEquals(false, shouldRestartOn416(404, downloadedBytes = 500, alreadyRestarted = false))
    }
}
