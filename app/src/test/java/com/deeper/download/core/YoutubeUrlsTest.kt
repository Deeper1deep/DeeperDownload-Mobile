package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeUrlsTest {

    @Test
    fun watchUrlIsAVideoUrl() {
        assertTrue(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun watchUrlWithExtraParametersStillNamesTheVideo() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s&list=PL1234567890123456&index=3"
        assertTrue(YoutubeUrls.isYouTubeVideoUrl(url))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId(url))
    }

    @Test
    fun mobileAndMusicHostsAreVideoUrls() {
        assertTrue(YoutubeUrls.isYouTubeVideoUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(YoutubeUrls.isYouTubeVideoUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun shortLinkIsAVideoUrl() {
        assertTrue(YoutubeUrls.isYouTubeVideoUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertNull(YoutubeUrls.videoId("https://youtu.be/"))
    }

    @Test
    fun shortsEmbedLiveAndLegacyLinksAreVideoUrls() {
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://www.youtube.com/live/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YoutubeUrls.videoId("https://www.youtube.com/v/dQw4w9WgXcQ"))
        assertEquals(
            "dQw4w9WgXcQ",
            YoutubeUrls.videoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"),
        )
        assertTrue(YoutubeUrls.isLiveUrl("https://www.youtube.com/live/dQw4w9WgXcQ"))
        assertFalse(YoutubeUrls.isLiveUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun nonVideoYouTubePagesAreNotVideoUrls() {
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/results?search_query=cats"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/@somechannel"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/channel/UC1234567890123456789012"))
        assertNull(YoutubeUrls.videoId("https://www.youtube.com/watch"))
        assertNull(YoutubeUrls.videoId("https://www.youtube.com/watch?v=too-short"))
    }

    @Test
    fun otherSitesAreNotYouTubeUrls() {
        assertFalse(YoutubeUrls.isYouTubeUrl("https://vimeo.com/123456"))
        assertFalse(YoutubeUrls.isYouTubeUrl("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(YoutubeUrls.isYouTubeUrl("https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://example.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun playlistWithoutAVideoIsAPlaylistOnlyUrl() {
        assertTrue(YoutubeUrls.isPlaylistOnlyUrl("https://www.youtube.com/playlist?list=PL1234567890123456"))
        assertTrue(YoutubeUrls.isPlaylistOnlyUrl("https://www.youtube.com/watch?list=PL1234567890123456"))
        assertFalse(YoutubeUrls.isPlaylistOnlyUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890123456"))
        assertFalse(YoutubeUrls.isPlaylistOnlyUrl("https://www.youtube.com/"))
    }

    @Test
    fun canonicalWatchUrlNormalisesEveryForm() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YoutubeUrls.canonicalWatchUrl("dQw4w9WgXcQ"),
        )
    }
}
