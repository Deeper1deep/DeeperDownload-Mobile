package com.deeper.download.engine

import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.YouTubeStreamOption
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ExtractionException

/**
 * Finished livestream replays through the real [LinkAnalyzer], with a
 * fake extractor: a replay must not be rejected for its live history or
 * for an unusual duration, valid streams must survive, and an
 * unsupported replay must fail with a meaningful error — never with a
 * fake video entry or a thumbnail-only fallback. No network, no live
 * YouTube.
 */
class YouTubeReplayTest {

    private class FakeSource(var behavior: Behavior) : YouTubeStreamSource {
        sealed interface Behavior {
            data class Video(val video: ExtractedYouTubeVideo) : Behavior
            data class Throw(val error: Throwable) : Behavior
        }

        val fetchedUrls = ArrayList<String>()

        override fun fetch(url: String): ExtractedYouTubeVideo {
            fetchedUrls += url
            return when (val current = behavior) {
                is Behavior.Video -> current.video
                is Behavior.Throw -> throw current.error
            }
        }
    }

    private fun combined(url: String, height: Int, bitrate: Int) =
        YouTubeStreamOption(url, "video/mp4", "mp4", height, bitrate, isVideoOnly = false)

    private fun audio(url: String, bitrate: Int, extension: String = "m4a", mime: String = "audio/mp4") =
        YouTubeStreamOption(url, mime, extension, 0, bitrate, isVideoOnly = false)

    private fun replay(
        videoStreams: List<YouTubeStreamOption> = listOf(
            combined("https://googlevideo.example/720", 720, 2_500_000),
            combined("https://googlevideo.example/360", 360, 800_000),
        ),
        audioStreams: List<YouTubeStreamOption> = listOf(audio("https://googlevideo.example/a160", 160)),
        durationSeconds: Long = 1610,
        isLive: Boolean = false,
        isPostLive: Boolean = true,
        hlsUrl: String? = "https://example.test/master.m3u8",
        title: String? = "HUGE ANNOUNCEMENT.",
    ) = ExtractedYouTubeVideo(title, durationSeconds, isLive, videoStreams, audioStreams, hlsUrl, isPostLive)

    private fun analyzerWith(video: ExtractedYouTubeVideo): Pair<LinkAnalyzer, FakeSource> {
        val source = FakeSource(FakeSource.Behavior.Video(video))
        return LinkAnalyzer(OkHttpClient(), source) to source
    }

    @Test
    fun finishedReplayReturnsCombinedStreamsFirst() = runBlocking {
        val (analyzer, source) = analyzerWith(replay())
        val result = analyzer.analyze("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), source.fetchedUrls)
        assertEquals("HUGE ANNOUNCEMENT.", result.title)
        assertEquals(
            listOf("HUGE ANNOUNCEMENT 720p · MP4.mp4", "HUGE ANNOUNCEMENT 360p · MP4.mp4", "HUGE ANNOUNCEMENT 160 kbps · M4A.m4a"),
            result.candidates.filter { !it.toMp3 }.map { it.fileName },
        )
        assertTrue("mp3 row offered", result.candidates.filter { !it.toMp3 }.any { it.toMp3 && it.fileName.endsWith(".mp3") })
        // A combined stream exists, so no HLS candidate is added.
        assertTrue(result.candidates.filter { !it.toMp3 }.all { !it.isStream })
        assertTrue(result.candidates.filter { !it.toMp3 }.all { it.referer == "https://www.youtube.com/watch?v=dQw4w9WgXcQ" })
    }

    @Test
    fun replayWithOnlyAudioStreamsStillOffersHlsVideo() = runBlocking {
        val (analyzer, _) = analyzerWith(replay(videoStreams = emptyList()))
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val names = result.candidates.filter { !it.toMp3 }.map { it.fileName }
        assertTrue("audio candidate kept", names.contains("HUGE ANNOUNCEMENT 160 kbps · M4A.m4a"))
        val hls = result.candidates.filter { !it.toMp3 }.single { it.isStream }
        assertEquals("https://example.test/master.m3u8", hls.url)
        assertEquals("HUGE ANNOUNCEMENT.ts", hls.fileName)
        assertEquals("video/mp2t", hls.mimeType)
    }

    @Test
    fun missingOrZeroDurationDoesNotRejectTheReplay() = runBlocking {
        for (duration in listOf(0L, -1L)) {
            val (analyzer, _) = analyzerWith(replay(durationSeconds = duration))
            val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            assertEquals(3, result.candidates.filter { !it.toMp3 }.count { !it.toMp3 })
        }
    }

    @Test
    fun ongoingLiveIsStillStreamOnlyDespiteStreamsAndDuration() {
        val (analyzer, _) = analyzerWith(replay(isLive = true, isPostLive = false))
        val error = runCatching { runBlocking { analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ") } }.exceptionOrNull()
        assertTrue(error is AnalysisException)
        assertEquals(AnalysisException.Kind.STREAM_ONLY, (error as AnalysisException).kind)
    }

    @Test
    fun extractorFailureIsNoMediaWithNoFakeEntry() {
        val source = FakeSource(FakeSource.Behavior.Throw(ExtractionException("layout changed")))
        val analyzer = LinkAnalyzer(OkHttpClient(), source)
        val error = runCatching { runBlocking { analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ") } }.exceptionOrNull()
        assertTrue(error is AnalysisException)
        assertEquals(AnalysisException.Kind.NO_MEDIA, (error as AnalysisException).kind)
    }

    @Test
    fun emptyReplayWithNoHlsIsNoMedia() {
        val (analyzer, _) = analyzerWith(replay(videoStreams = emptyList(), audioStreams = emptyList(), hlsUrl = null))
        val error = runCatching { runBlocking { analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ") } }.exceptionOrNull()
        assertTrue(error is AnalysisException)
        assertEquals(AnalysisException.Kind.NO_MEDIA, (error as AnalysisException).kind)
    }

    @Test
    fun storyboardAndSegmentStreamsDoNotBecomeCandidates() = runBlocking {
        val polluted = replay(
            videoStreams = listOf(
                combined("https://googlevideo.example/720", 720, 2_500_000),
                YouTubeStreamOption("https://i.ytimg.com/vi/x/hqdefault.jpg", "image/jpeg", "jpg", 0, 0, false),
                YouTubeStreamOption("https://googlevideo.example/seg-1.ts", "video/mp2t", "ts", 720, 2_500_000, false),
                YouTubeStreamOption("https://googlevideo.example/master.m3u8", "application/x-mpegURL", "m3u8", 720, 0, false),
            ),
        )
        val (analyzer, _) = analyzerWith(polluted)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertFalse(result.candidates.filter { !it.toMp3 }.any { it.url.contains("hqdefault") })
        assertFalse(result.candidates.filter { !it.toMp3 }.any { it.url.contains("seg-") })
        assertFalse(result.candidates.filter { !it.toMp3 }.any { it.url.endsWith(".m3u8") && !it.isStream })
        assertEquals(2, result.candidates.filter { !it.toMp3 }.count { !it.toMp3 })
    }
}
