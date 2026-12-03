package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueLogicTest {
    private fun item(id: String, state: String = "queued", priority: Int = 0, addedAt: Long = 0) =
        QueueItem(id = id, state = state, priority = priority, addedAt = addedAt)

    private fun ids(items: List<QueueItem>) = items.map { it.id }

    @Test
    fun emptyQueueStartsNothing() {
        assertTrue(pickNextToStart(emptyList(), runningCount = 0, maxConcurrent = 3).isEmpty())
    }

    @Test
    fun fillsTheFreeSlots() {
        val queue = listOf(item("a", addedAt = 1), item("b", addedAt = 2), item("c", addedAt = 3))
        assertEquals(listOf("a", "b"), ids(pickNextToStart(queue, runningCount = 1, maxConcurrent = 3)))
        assertEquals(listOf("a", "b", "c"), ids(pickNextToStart(queue, runningCount = 0, maxConcurrent = 3)))
    }

    @Test
    fun noFreeSlotsStartsNothing() {
        val queue = listOf(item("a", addedAt = 1))
        assertTrue(pickNextToStart(queue, runningCount = 3, maxConcurrent = 3).isEmpty())
        // Running beyond the limit (it was lowered, say) must not go negative.
        assertTrue(pickNextToStart(queue, runningCount = 5, maxConcurrent = 3).isEmpty())
        assertTrue(pickNextToStart(queue, runningCount = 0, maxConcurrent = 0).isEmpty())
    }

    @Test
    fun onlyQueuedItemsArePicked() {
        val queue = listOf(
            item("run", state = "running", priority = 99, addedAt = 1),
            item("pau", state = "paused", priority = 99, addedAt = 2),
            item("don", state = "done", priority = 99, addedAt = 3),
            item("fai", state = "failed", priority = 99, addedAt = 4),
            item("que", state = "queued", priority = 0, addedAt = 5),
        )
        assertEquals(listOf("que"), ids(pickNextToStart(queue, runningCount = 0, maxConcurrent = 5)))
    }

    @Test
    fun higherPriorityFirstThenOlderFirst() {
        val queue = listOf(
            item("low-new", priority = 1, addedAt = 100),
            item("high-late", priority = 5, addedAt = 300),
            item("high-early", priority = 5, addedAt = 200),
            item("low-old", priority = 1, addedAt = 50),
        )
        assertEquals(
            listOf("high-early", "high-late", "low-old", "low-new"),
            ids(pickNextToStart(queue, runningCount = 0, maxConcurrent = 10)),
        )
        // The slot limit cuts the same ordering short.
        assertEquals(
            listOf("high-early", "high-late"),
            ids(pickNextToStart(queue, runningCount = 0, maxConcurrent = 2)),
        )
    }

    @Test
    fun fewerQueuedThanSlotsReturnsAllOfThem() {
        val queue = listOf(item("a", addedAt = 1), item("b", state = "paused", addedAt = 2))
        assertEquals(listOf("a"), ids(pickNextToStart(queue, runningCount = 0, maxConcurrent = 10)))
    }
}
