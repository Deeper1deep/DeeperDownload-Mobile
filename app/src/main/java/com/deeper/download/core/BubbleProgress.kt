package com.deeper.download.core

/** What the floating bubble shows: how many downloads are running and their overall progress. */
data class BubbleState(
    /** Downloads that are running or waiting to run. */
    val count: Int,
    /** 0..100 over the downloads whose size is known; null when no running download has a known size. */
    val percent: Int?,
)

/** One download as the bubble sees it. Kept free of engine types so the rule is tested without a phone. */
data class BubbleItem(val active: Boolean, val totalBytes: Long, val downloadedBytes: Long)

/** Overall progress of the active downloads, or null when nothing is active (the bubble hides). */
fun bubbleState(items: List<BubbleItem>): BubbleState? {
    val active = items.filter { it.active }
    if (active.isEmpty()) return null
    val sized = active.filter { it.totalBytes > 0 }
    val percent = if (sized.isEmpty()) {
        null
    } else {
        val total = sized.sumOf { it.totalBytes }
        val done = sized.sumOf { it.downloadedBytes.coerceIn(0, it.totalBytes) }
        ((done * 100) / total).toInt().coerceIn(0, 100)
    }
    return BubbleState(active.size, percent)
}
