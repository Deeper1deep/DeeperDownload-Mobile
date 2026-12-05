package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeCaptureTest {

    private fun youTubeEntry(url: String) = DetectedMedia(
        url = url,
        kind = MediaKind.VIDEO,
        label = "Test Video",
        source = MediaSource.PLAYER,
    )

    @Test
    fun addedYouTubeEntryIsListed() {
        val collector = MediaCollector()
        assertTrue(collector.addDetected(youTubeEntry("https://www.youtube.com/watch?v=dQw4w9WgXcQ")))
        assertEquals(1, collector.listed.size)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", collector.listed.single().url)
    }

    @Test
    fun addingTheSameYouTubeEntryTwiceChangesNothing() {
        val collector = MediaCollector()
        val entry = youTubeEntry("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(collector.addDetected(entry))
        assertFalse(collector.addDetected(entry))
        assertEquals(1, collector.listed.size)
    }

    @Test
    fun youTubeEntryWinsOverOrdinaryRequestsAsTheMainVideo() {
        val collector = MediaCollector()
        collector.addRequest("https://cdn.example/clip.mp4")
        collector.addDetected(youTubeEntry("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        // The player's own video is the main entry; the plain file is hidden behind it, as for any main video.
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), collector.listed.map { it.url })
    }

    @Test
    fun clearingRemovesTheYouTubeEntry() {
        val collector = MediaCollector()
        collector.addDetected(youTubeEntry("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        collector.clear()
        assertTrue(collector.listed.isEmpty())
    }
}
