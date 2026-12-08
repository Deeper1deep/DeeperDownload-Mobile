package com.deeper.download.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class BlockingGateTest {

    @Test
    fun neverRunsMoreThanThePermits() = runBlocking {
        val gate = BlockingGate(2, Dispatchers.IO)
        val running = AtomicInteger()
        val peak = AtomicInteger()
        (1..8).map {
            async {
                gate.run {
                    val now = running.incrementAndGet()
                    peak.updateAndGet { maxOf(it, now) }
                    Thread.sleep(20)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(2, peak.get())
    }

    @Test
    fun aStuckCallReleasesItsCallerButKeepsItsPlace() = runBlocking {
        val gate = BlockingGate(1, Dispatchers.IO)
        val stuck = CountDownLatch(1)
        assertNull(withTimeoutOrNull(100) { gate.run { stuck.await() } })
        assertNull(withTimeoutOrNull(100) { gate.run { 1 } })
        stuck.countDown()
        assertEquals(2, withTimeoutOrNull(2000) { gate.run { 2 } })
    }
}
