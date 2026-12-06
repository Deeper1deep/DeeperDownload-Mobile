package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeFormatsTest {

    private fun combined(url: String, height: Int, bitrate: Int, extension: String = "mp4") =
        YouTubeStreamOption(url, "video/mp4", extension, height, bitrate, isVideoOnly = false)

    private fun videoOnly(url: String, height: Int, bitrate: Int) =
        YouTubeStreamOption(url, "video/mp4", "mp4", height, bitrate, isVideoOnly = true)

    private fun audio(url: String, bitrate: Int, extension: String = "m4a", mime: String = "audio/mp4") =
        YouTubeStreamOption(url, mime, extension, 0, bitrate, isVideoOnly = false)

    private fun video(
        videoStreams: List<YouTubeStreamOption> = emptyList(),
        audioStreams: List<YouTubeStreamOption> = emptyList(),
        durationSeconds: Long = 600,
        isLive: Boolean = false,
        hlsUrl: String? = null,
    ) = ExtractedYouTubeVideo("Test Video", durationSeconds, isLive, videoStreams, audioStreams, hlsUrl)

    @Test
    fun combinedStreamsComeFirstTallestFirst() {
        val options = YouTubeFormats.options(
            video(
                videoStreams = listOf(
                    combined("https://x/360", 360, 800_000),
                    combined("https://x/720", 720, 2_500_000),
                    combined("https://x/720-slow", 720, 1_500_000),
                ),
            ),
        )
        assertEquals(listOf("https://x/720", "https://x/720-slow", "https://x/360"), options.map { it.url })
        assertEquals("720p", options[0].label)
        assertEquals(187_500_000L, options[0].estimatedBytes)
        assertFalse(options[0].isVideoOnly)
        assertFalse(options[0].isAudioOnly)
    }

    @Test
    fun audioStreamsFollowFastestFirst() {
        val options = YouTubeFormats.options(
            video(
                videoStreams = listOf(combined("https://x/360", 360, 800_000)),
                audioStreams = listOf(audio("https://x/a48", 48_000, "opus", "audio/opus"), audio("https://x/a128", 128_000)),
            ),
        )
        assertEquals(listOf("https://x/360", "https://x/a128", "https://x/a48"), options.map { it.url })
        assertEquals("128 kbps", options[1].label)
        assertTrue(options[1].isAudioOnly)
        assertEquals(9_600_000L, options[1].estimatedBytes)
    }

    @Test
    fun videoOnlyStreamsAreLastAndFlagged() {
        val options = YouTubeFormats.options(
            video(
                videoStreams = listOf(
                    combined("https://x/360", 360, 800_000),
                    videoOnly("https://x/1080", 1080, 5_000_000),
                ),
            ),
        )
        assertEquals(listOf("https://x/360", "https://x/1080"), options.map { it.url })
        assertTrue(options[1].isVideoOnly)
        assertEquals("1080p", options[1].label)
    }

    @Test
    fun duplicateUrlsAreListedOnce() {
        val options = YouTubeFormats.options(
            video(videoStreams = listOf(combined("https://x/720", 720, 2_500_000), combined("https://x/720", 720, 2_500_000))),
        )
        assertEquals(1, options.size)
    }

    @Test
    fun estimatedBytesIsUnknownWithoutBitrateOrDuration() {
        assertEquals(-1, YouTubeFormats.estimatedBytes(0, 600))
        assertEquals(-1, YouTubeFormats.estimatedBytes(128_000, -1))
        assertEquals(-1, YouTubeFormats.estimatedBytes(128_000, 0))
        assertEquals(9_600_000L, YouTubeFormats.estimatedBytes(128_000, 600))
    }

    @Test
    fun videoOnlyStreamsFieldIsIncludedInThePresentationUnion() {
        val video = ExtractedYouTubeVideo(
            title = "Test Video",
            durationSeconds = 600,
            isLive = false,
            videoStreams = listOf(combined("https://x/360", 360, 800_000)),
            audioStreams = emptyList(),
            hlsUrl = null,
            videoOnlyStreams = listOf(videoOnly("https://x/1080", 1080, 5_000_000)),
            rawVideoOnlyStreams = 1,
        )
        val presentation = YouTubeFormats.presentation(video)
        assertEquals(listOf("https://x/360", "https://x/1080"), presentation.options.map { it.url })
        assertEquals(2, presentation.validatedVideo)
        assertTrue(presentation.options[1].isVideoOnly)
    }

    @Test
    fun heightOfParsesResolutionStrings() {
        assertEquals(720, YouTubeFormats.heightOf("720p"))
        assertEquals(720, YouTubeFormats.heightOf("720p60"))
        assertEquals(1080, YouTubeFormats.heightOf("1080p"))
        assertEquals(144, YouTubeFormats.heightOf("144p"))
        assertEquals(0, YouTubeFormats.heightOf(""))
        assertEquals(0, YouTubeFormats.heightOf("unknown"))
    }
}
