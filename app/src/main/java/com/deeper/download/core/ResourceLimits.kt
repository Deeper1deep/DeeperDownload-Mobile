package com.deeper.download.core

/**
 * Upper bounds on how much network and thread work the downloader may start, so a long queue or a
 * high connection setting cannot exhaust sockets, threads or memory. The user's settings stay as
 * they are; these only cap what is actually used. Phones with a small heap get tighter limits.
 */
object ResourceLimits {
    /** A heap limit at or below this marks a low-memory device. */
    const val LOW_MEMORY_HEAP_BYTES = 192L * 1024 * 1024

    private const val MAX_DOWNLOADS = 8
    private const val MAX_DOWNLOADS_LOW = 3
    private const val CONNECTION_BUDGET = 64
    private const val CONNECTION_BUDGET_LOW = 24
    private const val MAX_CONNECTIONS_LOW = 8

    /** Threads kept for work that is not a download connection (probes, saving, thumbnails). */
    private const val EXTRA_IO_THREADS = 16

    fun isLowMemory(maxHeapBytes: Long): Boolean = maxHeapBytes <= LOW_MEMORY_HEAP_BYTES

    /** Downloads that may run at once. The "unlimited" setting (0 or less) means the cap itself. */
    fun maxDownloads(setting: Int, lowMemory: Boolean): Int {
        val cap = if (lowMemory) MAX_DOWNLOADS_LOW else MAX_DOWNLOADS
        return if (setting <= 0) cap else minOf(setting, cap)
    }

    /**
     * Connections one download may open: its setting, but never more than the per-file cap, and
     * never more than an equal share of the total connection budget among the [slots] downloads
     * that may run at once (see [maxDownloads]), so the total stays inside the budget.
     */
    fun connectionsFor(setting: Int, slots: Int, lowMemory: Boolean): Int {
        val perFile = if (lowMemory) MAX_CONNECTIONS_LOW else ChunkPlan.MAX_CONNECTIONS
        val share = connectionBudget(lowMemory) / slots.coerceAtLeast(1)
        return setting.coerceAtLeast(1).coerceAtMost(perFile).coerceAtMost(share.coerceAtLeast(1))
    }

    fun connectionBudget(lowMemory: Boolean): Int = if (lowMemory) CONNECTION_BUDGET_LOW else CONNECTION_BUDGET

    /** Size of the shared blocking-I/O thread pool: every allowed connection plus a little headroom. */
    fun ioThreads(lowMemory: Boolean): Int = connectionBudget(lowMemory) + EXTRA_IO_THREADS
}
