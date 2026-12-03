package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryLogicTest {
    private fun entry(url: String, at: Long, title: String = "t-$url") =
        HistoryEntry(url = url, title = title, visitedAt = at)

    @Test
    fun emptyListGetsTheEntry() {
        val e = entry("https://a.com", at = 100)
        assertEquals(listOf(e), addVisit(emptyList(), e, maxSize = 2000))
    }

    @Test
    fun newUrlGoesFirstAndKeepsTheRestInOrder() {
        val history = listOf(entry("https://b.com", at = 90), entry("https://a.com", at = 80))
        val e = entry("https://c.com", at = 100)
        assertEquals(listOf(e, history[0], history[1]), addVisit(history, e, maxSize = 2000))
    }

    @Test
    fun repeatedUrlMovesToTheTopWithTheNewVisit() {
        val history = listOf(
            entry("https://c.com", at = 90),
            entry("https://a.com", at = 80, title = "old title"),
            entry("https://b.com", at = 70),
        )
        val revisit = entry("https://a.com", at = 100, title = "new title")
        val result = addVisit(history, revisit, maxSize = 2000)
        // Same size, the revisit is first with its new title/time, others keep order.
        assertEquals(
            listOf(revisit, history[0], history[2]),
            result,
        )
    }

    @Test
    fun revisitingTheTopUrlJustRefreshesIt() {
        val history = listOf(entry("https://a.com", at = 90), entry("https://b.com", at = 80))
        val revisit = entry("https://a.com", at = 100)
        assertEquals(listOf(revisit, history[1]), addVisit(history, revisit, maxSize = 2000))
    }

    @Test
    fun trimsTheOldestWhenFull() {
        val history = listOf(
            entry("https://c.com", at = 90),
            entry("https://b.com", at = 80),
            entry("https://a.com", at = 70),
        )
        val e = entry("https://d.com", at = 100)
        // Cap of 3: the new entry fits, the oldest (a.com) drops off.
        assertEquals(listOf(e, history[0], history[1]), addVisit(history, e, maxSize = 3))
    }

    @Test
    fun revisitWhenFullDoesNotDropAnUnrelatedEntry() {
        val history = listOf(
            entry("https://c.com", at = 90),
            entry("https://b.com", at = 80),
            entry("https://a.com", at = 70),
        )
        val revisit = entry("https://a.com", at = 100)
        // Removing the duplicate frees the slot, so nothing else is trimmed.
        assertEquals(
            listOf(revisit, history[0], history[1]),
            addVisit(history, revisit, maxSize = 3),
        )
    }

    @Test
    fun maxSizeEdgeCases() {
        val history = listOf(entry("https://b.com", at = 90), entry("https://a.com", at = 80))
        val e = entry("https://c.com", at = 100)
        assertEquals(listOf(e), addVisit(history, e, maxSize = 1))
        assertTrue(addVisit(history, e, maxSize = 0).isEmpty())
        assertTrue(addVisit(history, e, maxSize = -5).isEmpty())
        // A cap larger than the list changes nothing beyond the prepend.
        assertEquals(listOf(e) + history, addVisit(history, e, maxSize = 2000))
    }

    @Test
    fun inputListIsNotModified() {
        val history = listOf(entry("https://a.com", at = 80))
        addVisit(history, entry("https://b.com", at = 100), maxSize = 2000)
        assertEquals(listOf(entry("https://a.com", at = 80)), history)
    }
}
