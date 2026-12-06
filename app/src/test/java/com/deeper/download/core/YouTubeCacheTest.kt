package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The extraction cache: hits, 5-minute expiry, forget, and the entry cap. Fake clock, no network. */
class YouTubeCacheTest {

    private fun extraction(title: String) = ExtractedYouTubeVideo(
        title = title,
        durationSeconds = 60,
        isLive = false,
        videoStreams = emptyList(),
        audioStreams = emptyList(),
        hlsUrl = null,
    )

    @Test
    fun hitReturnsStoredExtraction() {
        val cache = YouTubeExtractionCache()
        val video = extraction("A")
        cache.put("https://www.youtube.com/watch?v=dQw4w9WgXcQ", video)
        assertEquals(video, cache.get("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(1, cache.size())
    }

    @Test
    fun differentSpellingsOfTheSameVideoShareOneEntry() {
        val cache = YouTubeExtractionCache()
        cache.put("https://youtu.be/dQw4w9WgXcQ", extraction("A"))
        assertEquals("A", cache.get("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx")?.title)
        assertEquals(1, cache.size())
    }

    @Test
    fun entryExpiresAfterFiveMinutes() {
        var now = 1_000L
        val cache = YouTubeExtractionCache(timeMs = { now })
        cache.put("https://www.youtube.com/watch?v=dQw4w9WgXcQ", extraction("A"))
        now += YouTubeExtractionCache.TTL_MS - 1
        assertEquals("A", cache.get("https://www.youtube.com/watch?v=dQw4w9WgXcQ")?.title)
        now += 1
        assertNull(cache.get("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(0, cache.size())
    }

    @Test
    fun forgetDropsTheEntry() {
        val cache = YouTubeExtractionCache()
        cache.put("https://www.youtube.com/watch?v=dQw4w9WgXcQ", extraction("A"))
        cache.forget("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNull(cache.get("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(0, cache.size())
    }

    @Test
    fun oldestEntryEvictedPastTheCap() {
        val cache = YouTubeExtractionCache(maxEntries = 3)
        repeat(4) { i ->
            cache.put("https://example.com/video$i", extraction("V$i"))
        }
        assertEquals(3, cache.size())
        assertNull(cache.get("https://example.com/video0"))
        assertEquals("V3", cache.get("https://example.com/video3")?.title)
    }

    @Test
    fun rePutRefreshesExpiryAndKeepsOneEntry() {
        var now = 1_000L
        val cache = YouTubeExtractionCache(timeMs = { now })
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        cache.put(url, extraction("A"))
        now += YouTubeExtractionCache.TTL_MS - 1
        cache.put(url, extraction("B"))
        now += YouTubeExtractionCache.TTL_MS - 1
        assertEquals("B", cache.get(url)?.title)
        assertEquals(1, cache.size())
    }
}
