package com.deeper.download.core

/**
 * One item in the download queue, reduced to what start-order decisions need.
 * [state] is one of "queued", "running", "paused", "done", "failed" — only
 * "queued" items can be started. Higher [priority] starts first.
 */
data class QueueItem(val id: String, val state: String, val priority: Int, val addedAt: Long)

/**
 * Picks which queued downloads may start now, mirroring how `DownloadEngine`'s
 * queue pump respects the concurrency limit:
 *
 * - Free slots are `maxConcurrent - runningCount`, never below zero — when the
 *   limit is already reached (or passed), nothing starts.
 * - Only items with state `"queued"` are eligible; running, paused, done and
 *   failed items are never (re)started by this function.
 * - Eligible items are ordered by higher [QueueItem.priority] first, then by
 *   older [QueueItem.addedAt] first, and at most the free slots are returned.
 */
fun pickNextToStart(queue: List<QueueItem>, runningCount: Int, maxConcurrent: Int): List<QueueItem> {
    val slots = (maxConcurrent - runningCount).coerceAtLeast(0)
    if (slots == 0) return emptyList()
    return queue
        .filter { it.state == "queued" }
        .sortedWith(compareByDescending<QueueItem> { it.priority }.thenBy { it.addedAt })
        .take(slots)
}
