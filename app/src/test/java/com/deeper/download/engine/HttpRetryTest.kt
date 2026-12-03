package com.deeper.download.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HttpRetryTest {
    private fun fail(code: Int, retryAfterMs: Long? = null) = SegmentedDownloader.HttpStatusException(code, retryAfterMs)

    @Test
    fun retriesAThrottleThenSucceeds() {
        var calls = 0
        val waits = mutableListOf<Long>()
        val result = runBlocking {
            withHttpRetry(wait = { waits += it }) {
                calls++
                if (calls < 3) throw fail(429) else "ok"
            }
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
        assertEquals(2, waits.size)
        assertTrue(waits[1] >= waits[0] / 2)
    }

    @Test
    fun honoursRetryAfter() {
        var calls = 0
        val waits = mutableListOf<Long>()
        runBlocking {
            withHttpRetry(wait = { waits += it }) {
                calls++
                if (calls == 1) throw fail(503, 7000L) else Unit
            }
        }
        assertEquals(listOf(7000L), waits)
    }

    @Test
    fun givesUpAfterTheCapAndKeepsTheLastStatus() {
        var calls = 0
        val error = runCatching {
            runBlocking { withHttpRetry(maxRetries = 3, wait = {}) { calls++; throw fail(503) } }
        }.exceptionOrNull()
        assertEquals(4, calls) // first try + 3 retries
        assertEquals(503, (error as SegmentedDownloader.HttpStatusException).code)
    }

    @Test
    fun otherClientErrorsAreNeverRetried() {
        for (code in listOf(400, 401, 403, 404, 410, 416)) {
            var calls = 0
            val error = runCatching {
                runBlocking { withHttpRetry(wait = { throw AssertionError("must not wait") }) { calls++; throw fail(code) } }
            }.exceptionOrNull()
            assertEquals("status $code", 1, calls)
            assertEquals(code, (error as SegmentedDownloader.HttpStatusException).code)
        }
    }

    @Test
    fun networkErrorsPassThroughToTheCallersOwnLoop() {
        var calls = 0
        val error = runCatching {
            runBlocking { withHttpRetry(wait = {}) { calls++; throw IOException("reset") } }
        }.exceptionOrNull()
        assertEquals(1, calls)
        assertTrue(error is IOException)
    }
}
