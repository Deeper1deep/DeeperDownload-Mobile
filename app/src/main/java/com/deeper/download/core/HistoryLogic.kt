package com.deeper.download.core

/** One visited page, as the browser history in `docs/SPEC_browser_tabs_history.md` stores it. */
data class HistoryEntry(val url: String, val title: String, val visitedAt: Long)

/**
 * Adds one visit to a browsing history kept newest-first, per
 * `docs/SPEC_browser_tabs_history.md` (the spec caps history at 2,000 entries;
 * the caller passes that cap as [maxSize]).
 *
 * - [entry] becomes the first item.
 * - Any older entry with the same URL is removed — a page appears once, at its
 *   most recent visit, with the newest title and time. URLs are compared as exact
 *   strings; normalising URLs (trailing slashes, casing) is the caller's job.
 * - The result is trimmed to [maxSize], dropping the oldest entries. A [maxSize]
 *   of 0 or less holds nothing and returns an empty list.
 *
 * The input list is not modified; a new list is returned.
 */
fun addVisit(history: List<HistoryEntry>, entry: HistoryEntry, maxSize: Int): List<HistoryEntry> {
    if (maxSize <= 0) return emptyList()
    val rest = history.filterNot { it.url == entry.url }
    return (listOf(entry) + rest).take(maxSize)
}
