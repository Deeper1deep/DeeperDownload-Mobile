package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineDebounceTest {

    private class Fake(initial: Boolean = true, grace: Long = 3000) {
        val published = ArrayList<Boolean>()
        private var now = 0L
        private val timers = ArrayList<Triple<Long, () -> Unit, BooleanArray>>()
        val debounce = OfflineDebounce(
            grace,
            { delay, block ->
                val cancelled = BooleanArray(1)
                timers += Triple(now + delay, block, cancelled)
                ({ cancelled[0] = true })
            },
            { published += it },
            initial,
        )

        fun advance(ms: Long) {
            now += ms
            val due = timers.filter { it.first <= now && !it.third[0] }
            timers.removeAll(due)
            due.forEach { it.second() }
        }
    }

    @Test
    fun aBriefDropIsNeverReported() {
        val f = Fake()
        f.debounce.onRaw(false)
        f.advance(1000)
        f.debounce.onRaw(true)
        f.advance(10_000)
        assertEquals(emptyList<Boolean>(), f.published)
    }

    @Test
    fun aLongDropIsReportedOnceAfterTheGracePeriod() {
        val f = Fake()
        f.debounce.onRaw(false)
        f.advance(2999)
        assertEquals(emptyList<Boolean>(), f.published)
        f.advance(1)
        assertEquals(listOf(false), f.published)
    }

    @Test
    fun comingBackOnlineIsReportedAtOnceAfterARealDrop() {
        val f = Fake()
        f.debounce.onRaw(false)
        f.advance(3000)
        f.debounce.onRaw(true)
        assertEquals(listOf(false, true), f.published)
    }

    @Test
    fun repeatedOfflineSignalsDoNotRestartTheTimer() {
        val f = Fake()
        f.debounce.onRaw(false)
        f.advance(2000)
        f.debounce.onRaw(false)
        f.advance(1000)
        assertEquals(listOf(false), f.published)
    }

    @Test
    fun startingOfflineAndGoingOnlineIsReported() {
        val f = Fake(initial = false)
        f.debounce.onRaw(false)
        f.advance(10_000)
        assertEquals(emptyList<Boolean>(), f.published)
        f.debounce.onRaw(true)
        assertEquals(listOf(true), f.published)
    }
}
