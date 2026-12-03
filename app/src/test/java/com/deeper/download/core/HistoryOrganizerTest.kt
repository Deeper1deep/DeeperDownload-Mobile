package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryOrganizerTest {

    // 2026-12-03T10:00:00Z — a Thursday morning in UTC, noon in Cairo (UTC+2).
    private val now = 1_796_292_000_000L
    private val hour = 3_600_000L
    private val day = 86_400_000L

    private fun entry(title: String, at: Long) = HistoryEntry("https://$title.example.com", title, at)

    @Test
    fun groupsByDayNewestFirst() {
        val entries = listOf(
            entry("today", now - hour),
            entry("yesterday", now - day - hour),
            entry("old", now - 10 * day),
            entry("today2", now - 2 * hour),
        )
        val groups = groupHistoryByDay(entries, now, utcOffsetMinutes = 0)
        assertEquals(3, groups.size)
        assertEquals(HistoryDayLabel.TODAY, groups[0].label)
        assertEquals(listOf("today", "today2"), groups[0].entries.map { it.title })
        assertEquals(HistoryDayLabel.YESTERDAY, groups[1].label)
        assertEquals(HistoryDayLabel.EARLIER, groups[2].label)
    }

    @Test
    fun timezoneMovesTheDayBoundary() {
        // 23:30 UTC is already 01:30 the next day at UTC+2.
        val lateUtc = now + 13 * hour + 30 * 60_000L // 23:30 UTC the same day
        val entries = listOf(entry("late", lateUtc))
        val utc = groupHistoryByDay(entries, now, utcOffsetMinutes = 0)
        val cairo = groupHistoryByDay(entries, now, utcOffsetMinutes = 120)
        assertEquals(dayIndexOf(now, 0), utc[0].dayIndex)
        assertEquals(dayIndexOf(now, 0) + 1, cairo[0].dayIndex)
        assertEquals(HistoryDayLabel.TODAY, cairo[0].label) // future day counts as today
    }

    @Test
    fun clearRangeCutoffs() {
        assertEquals(now - hour, clearRangeCutoff(ClearRange.LAST_HOUR, now, 0))
        assertEquals(dayStartMs(dayIndexOf(now, 0), 0), clearRangeCutoff(ClearRange.TODAY, now, 0))
        assertEquals(dayStartMs(dayIndexOf(now, 0) - 6, 0), clearRangeCutoff(ClearRange.LAST_7_DAYS, now, 0))
        assertEquals(Long.MIN_VALUE, clearRangeCutoff(ClearRange.ALL_TIME, now, 0))

        val entries = listOf(
            entry("now", now),
            entry("hourAgo", now - hour - 1),
            entry("yesterday", now - day),
            entry("weekAgo", now - 8 * day),
        )
        assertEquals(
            listOf("hourAgo", "yesterday", "weekAgo"),
            keepEntriesBefore(entries, clearRangeCutoff(ClearRange.LAST_HOUR, now, 0)).map { it.title },
        )
        assertEquals(
            listOf("weekAgo"),
            keepEntriesBefore(entries, clearRangeCutoff(ClearRange.LAST_7_DAYS, now, 0)).map { it.title },
        )
        assertTrue(keepEntriesBefore(entries, clearRangeCutoff(ClearRange.ALL_TIME, now, 0)).isEmpty())
    }

    @Test
    fun searchUsesNormalizedMatching() {
        val entries = listOf(
            HistoryEntry("https://news.example.com/1", "أخبار عاجلة", now),
            HistoryEntry("https://video.example.com/2", "Cooking show", now),
        )
        assertEquals(1, searchHistory(entries, "اخبار").size)
        assertEquals(1, searchHistory(entries, "COOKING").size)
        assertEquals(2, searchHistory(entries, "").size)
        assertEquals(0, searchHistory(entries, "sports").size)
    }
}
