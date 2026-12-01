package com.deeper.download.core

/**
 * A shared speed limit. Every reader asks how long to wait before handling the bytes it just read;
 * the answers add up so that all readers together stay under [bytesPerSecond].
 * A rate of 0 means unlimited. The rate can change while downloads are running.
 */
class RateLimiter(
    bytesPerSecond: Long = 0,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    @Volatile
    var bytesPerSecond: Long = bytesPerSecond

    private var nextFreeNs: Long = 0

    /** Milliseconds the caller must wait before using [bytes] bytes. */
    @Synchronized
    fun reserve(bytes: Int): Long {
        val rate = bytesPerSecond
        if (rate <= 0 || bytes <= 0) return 0
        val now = nanoTime()
        if (nextFreeNs < now) nextFreeNs = now
        val waitNs = nextFreeNs - now
        nextFreeNs += bytes * 1_000_000_000L / rate
        return waitNs / 1_000_000
    }
}
