package com.deeper.download.core

/**
 * A short-lived, in-memory cache of YouTube extraction results.
 *
 * Keyed by the canonical watch URL, so every spelling of the same video
 * (Shorts, youtu.be, a watch URL carrying playlist parameters) hits the
 * same entry. Entries live [TTL_MS] (5 minutes): long enough to avoid
 * re-extracting on every sheet refresh or Add-Link re-analysis, short
 * enough that the signed stream URLs inside a cached result do not go
 * stale for long. At most [MAX_ENTRIES] entries are kept; the oldest
 * entry is evicted first (insertion order, no access-order promotion).
 * Process-lifetime only, never persisted: a cached result's URLs are
 * metadata for choosing a quality, and fresh resolution always
 * bypasses the cache with [forget] first.
 *
 * [timeMs] is injectable so expiry is deterministic in tests.
 * Thread-safe: extraction and key resolution run on different I/O
 * threads.
 */
class YouTubeExtractionCache(
    private val timeMs: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = MAX_ENTRIES,
) {
    private data class Entry(val video: ExtractedYouTubeVideo, val expiresAtMs: Long)

    private val entries = LinkedHashMap<String, Entry>()

    /** The cached result for [url], or null when absent or expired. Expired entries are pruned on lookup. */
    @Synchronized
    fun get(url: String): ExtractedYouTubeVideo? {
        val key = cacheKey(url)
        val entry = entries[key] ?: return null
        if (timeMs() >= entry.expiresAtMs) {
            entries.remove(key)
            return null
        }
        return entry.video
    }

    /** Stores [video] under [url]'s canonical key, evicting the oldest entries past the cap. */
    @Synchronized
    fun put(url: String, video: ExtractedYouTubeVideo) {
        val key = cacheKey(url)
        entries.remove(key)
        entries[key] = Entry(video, timeMs() + TTL_MS)
        while (entries.size > maxEntries) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    /** Drops the entry for [url], if any. Called before every fresh (cache-bypassing) resolution. */
    @Synchronized
    fun forget(url: String) {
        entries.remove(cacheKey(url))
    }

    /** Current entry count, for tests. */
    @Synchronized
    fun size(): Int = entries.size

    private fun cacheKey(url: String): String =
        YoutubeUrls.videoId(url)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: url

    companion object {
        /** 5 minutes: deliberately shorter than DL's 10-minute results cache, because the cached URLs expire. */
        const val TTL_MS: Long = 5 * 60 * 1000L
        const val MAX_ENTRIES: Int = 50
    }
}
