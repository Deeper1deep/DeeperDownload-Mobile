package com.deeper.download.engine

import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.YouTubeStreamOption
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import java.io.IOException

class LinkAnalyzerYouTubeTest {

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

    private fun videoOnly(url: String, height: Int, bitrate: Int) =
        YouTubeStreamOption(url, "video/mp4", "mp4", height, bitrate, isVideoOnly = true)

    private fun audio(url: String, bitrate: Int, extension: String = "m4a", mime: String = "audio/mp4") =
        YouTubeStreamOption(url, mime, extension, 0, bitrate, isVideoOnly = false)

    private fun standardVideo(isLive: Boolean = false) = ExtractedYouTubeVideo(
        title = "Test Video",
        durationSeconds = 600,
        isLive = isLive,
        videoStreams = listOf(
            combined("https://googlevideo.example/360", 360, 800_000),
            combined("https://googlevideo.example/720", 720, 2_500_000),
            videoOnly("https://googlevideo.example/1080", 1080, 5_000_000),
        ),
        audioStreams = listOf(audio("https://googlevideo.example/a128", 128_000), audio("https://googlevideo.example/a48", 48_000, "opus", "audio/opus")),
        hlsUrl = null,
    )

    private fun analyzerWith(video: ExtractedYouTubeVideo): Pair<LinkAnalyzer, FakeSource> {
        val source = FakeSource(FakeSource.Behavior.Video(video))
        return LinkAnalyzer(OkHttpClient(), source) to source
    }

    private fun analyzeError(analyzer: LinkAnalyzer, url: String): AnalysisException {
        val error = runCatching { runBlocking { analyzer.analyze(url) } }.exceptionOrNull()
        return error as? AnalysisException ?: throw AssertionError("Expected AnalysisException, got $error")
    }

    @Test
    fun watchUrlReturnsCombinedThenAudioCandidates() = runBlocking {
        val (analyzer, source) = analyzerWith(standardVideo())
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val result = analyzer.analyze(url)
        assertEquals(listOf(url), source.fetchedUrls)
        assertEquals("Test Video", result.title)
        assertTrue(result.isPage)
        // The picture-only 1080p stream is joined with the best sound stream and comes first.
        assertEquals("https://googlevideo.example/a128", result.candidates[0].audioUrl)
        val names = result.candidates.filter { it.audioUrl == null && !it.toMp3 }.map { it.fileName }
        assertEquals(
            listOf("Test Video 720p.mp4", "Test Video 360p.mp4", "Test Video 128 kbps.m4a", "Test Video 48 kbps.opus"),
            names,
        )
        assertTrue(result.candidates.all { !it.isStream })
        assertTrue(result.candidates.all { it.referer == url })
        val plain = result.candidates.filter { it.audioUrl == null && !it.toMp3 }
        assertEquals(187_500_000L, plain[0].sizeBytes)
        assertEquals("video/mp4", plain[0].mimeType)
    }

    @Test
    fun shortsAndShortLinksUseTheExtractorWithTheCanonicalWatchUrl() = runBlocking {
        val (analyzer, source) = analyzerWith(standardVideo())
        analyzer.analyze("https://www.youtube.com/shorts/dQw4w9WgXcQ")
        analyzer.analyze("https://youtu.be/dQw4w9WgXcQ")
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            ),
            source.fetchedUrls,
        )
    }

    @Test
    fun watchUrlCarryingPlaylistParametersFetchesOnlyTheCanonicalWatchUrl() = runBlocking {
        val (analyzer, source) = analyzerWith(standardVideo())
        val result = analyzer.analyze(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890123456&index=3&pp=xyz&si=abc",
        )
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), source.fetchedUrls)
        assertTrue("candidates carry the canonical watch URL as Referer", result.candidates.all { it.referer == "https://www.youtube.com/watch?v=dQw4w9WgXcQ" })
    }

    @Test
    fun unavailableVideoMapsToUnavailableNotNoMedia() {
        val source = FakeSource(
            FakeSource.Behavior.Throw(
                YouTubeUnavailableException(YouTubeUnavailableException.Reason.AGE_RESTRICTED),
            ),
        )
        val analyzer = LinkAnalyzer(OkHttpClient(), source)
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.UNAVAILABLE, error.kind)
    }

    @Test
    fun networkFailureMapsToNetwork() {
        val source = FakeSource(FakeSource.Behavior.Throw(IOException("down")))
        val analyzer = LinkAnalyzer(OkHttpClient(), source)
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.NETWORK, error.kind)
    }

    @Test
    fun parseFailureMapsToNoMedia() {
        val source = FakeSource(FakeSource.Behavior.Throw(ExtractionException("layout changed")))
        val analyzer = LinkAnalyzer(OkHttpClient(), source)
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.NO_MEDIA, error.kind)
    }

    @Test
    fun liveVideoMapsToStreamOnly() {
        val (analyzer, _) = analyzerWith(standardVideo(isLive = true))
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.STREAM_ONLY, error.kind)
    }

    @Test
    fun playlistLinkIsRejectedWithoutExtraction() {
        val (analyzer, source) = analyzerWith(standardVideo())
        val error = analyzeError(analyzer, "https://www.youtube.com/playlist?list=PL1234567890123456")
        assertEquals(AnalysisException.Kind.PLAYLIST, error.kind)
        assertTrue(source.fetchedUrls.isEmpty())
    }

    @Test
    fun noStreamsAndNoHlsMapsToNoMedia() {
        val empty = standardVideo().copy(videoStreams = emptyList(), audioStreams = emptyList())
        val (analyzer, _) = analyzerWith(empty)
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.NO_MEDIA, error.kind)
    }

    @Test
    fun videoOnlyStreamsAloneMapToNoMedia() {
        val onlySeparate = standardVideo().copy(
            videoStreams = listOf(videoOnly("https://googlevideo.example/1080", 1080, 5_000_000)),
            audioStreams = emptyList(),
        )
        val (analyzer, _) = analyzerWith(onlySeparate)
        val error = analyzeError(analyzer, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(AnalysisException.Kind.NO_MEDIA, error.kind)
    }

    @Test
    fun hlsFallbackIsOfferedWhenNoDirectStreamExists() = runBlocking {
        val hlsOnly = standardVideo().copy(videoStreams = emptyList(), audioStreams = emptyList(), hlsUrl = "https://example.test/master.m3u8")
        val (analyzer, _) = analyzerWith(hlsOnly)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val candidate = result.candidates.single()
        assertTrue(candidate.isStream)
        assertEquals("https://example.test/master.m3u8", candidate.url)
        assertEquals("Test Video.ts", candidate.fileName)
        assertEquals("video/mp2t", candidate.mimeType)
    }

    @Test
    fun titleFallsBackToVideoWhenMissing() = runBlocking {
        val untitled = standardVideo().copy(title = null)
        val (analyzer, _) = analyzerWith(untitled)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals("video 720p.mp4", result.candidates.first { it.audioUrl == null }.fileName)
        assertFalse(result.candidates.isEmpty())
    }
}
