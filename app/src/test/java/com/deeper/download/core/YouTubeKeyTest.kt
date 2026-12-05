package com.deeper.download.core

import com.deeper.download.engine.QualityGoneException
import com.deeper.download.engine.ResolvedQuality
import com.deeper.download.engine.YouTubeKeyResolver
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Stable quality keys and fresh re-resolution. No network: [fetch] is a fake. */
class YouTubeKeyTest {

    private fun stream(
        url: String,
        height: Int,
        isVideoOnly: Boolean,
        codec: String? = null,
        extension: String = "mp4",
    ) = YouTubeStreamOption(
        url = url,
        height = height,
        fps = 0,
        bitrate = 0,
        extension = extension,
        mimeType = "video/mp4",
        isVideoOnly = isVideoOnly,
        isAudioOnly = false,
        codec = codec,
    )

    private fun audio(url: String) = YouTubeStreamOption(
        url = url,
        height = 0,
        fps = 0,
        bitrate = 128_000,
        extension = "m4a",
        mimeType = "audio/mp4",
        isVideoOnly = false,
        isAudioOnly = true,
        codec = "mp4a.40.2",
    )

    private fun video(videoStreams: List<YouTubeStreamOption>, videoOnlyStreams: List<YouTubeStreamOption>) =
        ExtractedYouTubeVideo(
            title = "Test",
            durationSeconds = 600,
            isLive = false,
            videoStreams = videoStreams,
            audioStreams = listOf(audio("https://example.com/a.m4a")),
            hlsUrl = null,
            videoOnlyStreams = videoOnlyStreams,
        )

    @Test
    fun stableKeyShape() {
        assertEquals("1080p|MP4", YouTubeQualityList.stableKeyFor(1080, 0, "MP4", isAv1 = false, isCombined = false))
        assertEquals("1080p[60]|MP4", YouTubeQualityList.stableKeyFor(1080, 60, "MP4", isAv1 = false, isCombined = false))
        assertEquals("1080p|MP4", YouTubeQualityList.stableKeyFor(1080, 30, "MP4", isAv1 = false, isCombined = false))
        assertEquals("1080p|MP4 AV1", YouTubeQualityList.stableKeyFor(1080, 0, "MP4", isAv1 = true, isCombined = false))
        assertEquals("720p|MP4+A", YouTubeQualityList.stableKeyFor(720, 0, "MP4", isAv1 = false, isCombined = true))
        assertEquals("audio|M4A", YouTubeQualityList.audioStableKey("m4a"))
        assertEquals("audio|WEBM", YouTubeQualityList.audioStableKey("webm"))
    }

    @Test
    fun alternateKeyAddsAndRemovesAv1() {
        assertEquals("1080p|MP4 AV1", YouTubeQualityList.alternateStableKey("1080p|MP4"))
        assertEquals("1080p|MP4", YouTubeQualityList.alternateStableKey("1080p|MP4 AV1"))
        assertEquals("1080p|MP4 AV1+A", YouTubeQualityList.alternateStableKey("1080p|MP4+A"))
        assertEquals("1080p|MP4+A", YouTubeQualityList.alternateStableKey("1080p|MP4 AV1+A"))
        assertEquals("audio|M4A", YouTubeQualityList.alternateStableKey("audio|M4A"))
    }

    @Test
    fun keysAreUrlIndependent() {
        val first = YouTubeQualityList.buildQualityList(
            video(
                videoStreams = listOf(stream("https://a.example.com/1", 1080, isVideoOnly = false)),
                videoOnlyStreams = emptyList(),
            ),
        )
        val second = YouTubeQualityList.buildQualityList(
            video(
                videoStreams = listOf(stream("https://b.example.com/9?sig=zzz", 1080, isVideoOnly = false)),
                videoOnlyStreams = emptyList(),
            ),
        )
        assertEquals(first.map { it.sourceKey }, second.map { it.sourceKey })
    }

    @Test
    fun exactKeyResolvesToFreshUrls() = runTest {
        val extraction = video(
            videoStreams = emptyList(),
            videoOnlyStreams = listOf(stream("https://example.com/fresh1080.mp4", 1080, isVideoOnly = true)),
        )
        val forgotten = ArrayList<String>()
        val fetched = ArrayList<String>()
        val resolved = YouTubeKeyResolver.resolveKey(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx",
            key = "1080p|MP4",
            fetch = { url -> fetched += url; extraction },
            forget = { url -> forgotten += url },
        )
        assertEquals(ResolvedQuality("https://example.com/fresh1080.mp4", "https://example.com/a.m4a"), resolved)
        // The cache is bypassed with the canonical URL, and the fetch
        // receives the canonical URL too (playlist parameters dropped).
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), forgotten)
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), fetched)
    }

    @Test
    fun av1AlternativeKeyResolvesWhenAv1RowIsAllThatIsOffered() = runTest {
        val extraction = video(
            videoStreams = emptyList(),
            videoOnlyStreams = listOf(
                stream("https://example.com/av1.mp4", 1080, isVideoOnly = true, codec = "av01.0.08M.08"),
            ),
        )
        val resolved = YouTubeKeyResolver.resolveKey(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            key = "1080p|MP4",
            fetch = { extraction },
            forget = {},
            sdkInt = 34,
        )
        assertEquals("https://example.com/av1.mp4", resolved.videoUrl)
    }

    @Test
    fun missingKeyThrowsQualityGone() = runTest {
        val extraction = video(
            videoStreams = listOf(stream("https://example.com/c720.mp4", 720, isVideoOnly = false)),
            videoOnlyStreams = emptyList(),
        )
        try {
            YouTubeKeyResolver.resolveKey(
                pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                key = "1080p|MP4",
                fetch = { extraction },
                forget = {},
            )
            org.junit.Assert.fail("expected QualityGoneException")
        } catch (e: QualityGoneException) {
            assertEquals("1080p|MP4", e.key)
        }
    }
}
