package com.deeper.download.core

private const val DAY_MS = 86_400_000L
private const val HOUR_MS = 3_600_000L

/** The day number (days since the epoch) of [epochMs] in the zone [utcOffsetMinutes] ahead of UTC. */
fun dayIndexOf(epochMs: Long, utcOffsetMinutes: Int): Long =
    Math.floorDiv(epochMs + utcOffsetMinutes.toLong() * 60_000L, DAY_MS)

/** The epoch millis at which day [dayIndex] starts in the zone [utcOffsetMinutes] ahead of UTC. */
fun dayStartMs(dayIndex: Long, utcOffsetMinutes: Int): Long =
    dayIndex * DAY_MS - utcOffsetMinutes.toLong() * 60_000L

/** Which section a history day belongs to, relative to today. */
enum class HistoryDayLabel { TODAY, YESTERDAY, EARLIER }

/** The label for [dayIndex] when today is [todayIndex]. Future days count as TODAY. */
fun historyDayLabel(dayIndex: Long, todayIndex: Long): HistoryDayLabel = when {
    dayIndex >= todayIndex -> HistoryDayLabel.TODAY
    dayIndex == todayIndex - 1 -> HistoryDayLabel.YESTERDAY
    else -> HistoryDayLabel.EARLIER
}

/** One day's history entries, in the order they were given (the store keeps them newest-first). */
data class HistoryDayGroup(val dayIndex: Long, val label: HistoryDayLabel, val entries: List<HistoryEntry>)

/**
 * Groups history entries by calendar day in the given zone, newest day
 * first. Entries keep their relative order inside a group. Days are
 * labelled TODAY / YESTERDAY / EARLIER relative to [nowMs].
 */
fun groupHistoryByDay(entries: List<HistoryEntry>, nowMs: Long, utcOffsetMinutes: Int): List<HistoryDayGroup> {
    val today = dayIndexOf(nowMs, utcOffsetMinutes)
    val byDay = LinkedHashMap<Long, MutableList<HistoryEntry>>()
    for (entry in entries) {
        byDay.getOrPut(dayIndexOf(entry.visitedAt, utcOffsetMinutes)) { ArrayList() }.add(entry)
    }
    return byDay.entries
        .sortedByDescending { it.key }
        .map { (day, dayEntries) -> HistoryDayGroup(day, historyDayLabel(day, today), dayEntries) }
}

/** The ranges the "clear history" dialog offers. */
enum class ClearRange { LAST_HOUR, TODAY, LAST_7_DAYS, ALL_TIME }

/**
 * The cutoff for clearing: entries visited at or after the returned
 * epoch millis are removed. ALL_TIME returns [Long.MIN_VALUE] (removes
 * everything). TODAY starts at the local midnight of [nowMs];
 * LAST_7_DAYS covers today and the six days before it.
 */
fun clearRangeCutoff(range: ClearRange, nowMs: Long, utcOffsetMinutes: Int): Long = when (range) {
    ClearRange.LAST_HOUR -> nowMs - HOUR_MS
    ClearRange.TODAY -> dayStartMs(dayIndexOf(nowMs, utcOffsetMinutes), utcOffsetMinutes)
    ClearRange.LAST_7_DAYS -> dayStartMs(dayIndexOf(nowMs, utcOffsetMinutes) - 6, utcOffsetMinutes)
    ClearRange.ALL_TIME -> Long.MIN_VALUE
}

/** The entries that survive clearing everything at or after [cutoffMs]. */
fun keepEntriesBefore(entries: List<HistoryEntry>, cutoffMs: Long): List<HistoryEntry> =
    entries.filter { it.visitedAt < cutoffMs }

/** History entries matching [query] (title or URL), in their given order. */
fun searchHistory(entries: List<HistoryEntry>, query: String): List<HistoryEntry> =
    if (query.isBlank()) entries else entries.filter { textMatches(query, it.title, it.url) }
