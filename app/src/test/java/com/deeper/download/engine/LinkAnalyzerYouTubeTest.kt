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
    fun watchUrlReturnsQualityListCandidates() = runBlocking {
        // CHANGED (YouTube quality-list port): the picture-only 1080p
        // stream is now paired with the M4A audio and listed first as a
        // complete download, with quality-list labels; exactly one
        // audio-only candidate remains (the best audio), and the
        // paired row carries its audio URL, merge container and
        // stable key for the engine.
        val (analyzer, source) = analyzerWith(standardVideo())
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val result = analyzer.analyze(url)
        assertEquals(listOf(url), source.fetchedUrls)
        assertEquals("Test Video", result.title)
        assertTrue(result.isPage)
        // The picture-only 1080p stream is joined with the best sound stream and comes first.
        assertEquals("https://googlevideo.example/a128", result.candidates.filter { !it.toMp3 }[0].audioUrl)
        val names = result.candidates.filter { !it.toMp3 }.filter { it.audioUrl == null && !it.toMp3 }.map { it.fileName }
        assertEquals(
            listOf(
                "Test Video 1080p · MP4.mp4",
                "Test Video 720p · MP4.mp4",
                "Test Video 360p · MP4.mp4",
                "Test Video 128 kbps · M4A.m4a",
            ),
            names,
        )
        assertTrue(result.candidates.filter { !it.toMp3 }.all { !it.isStream })
        assertTrue(result.candidates.filter { !it.toMp3 }.all { it.referer == url })
        assertEquals(384_600_000L, result.candidates.filter { !it.toMp3 }[0].sizeBytes)
        assertEquals("video/mp4", result.candidates.filter { !it.toMp3 }[0].mimeType)
        assertEquals("https://googlevideo.example/a128", result.candidates.filter { !it.toMp3 }[0].audioUrl)
        assertEquals("mp4", result.candidates.filter { !it.toMp3 }[0].mergeContainer)
        assertEquals("1080p|MP4", result.candidates.filter { !it.toMp3 }[0].sourceKey)
        assertEquals(url, result.candidates.filter { !it.toMp3 }[0].sourcePage)
        assertEquals(null, result.candidates.filter { !it.toMp3 }[1].audioUrl)
        assertEquals("720p|MP4+A", result.candidates.filter { !it.toMp3 }[1].sourceKey)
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
        assertTrue("candidates carry the canonical watch URL as Referer", result.candidates.filter { !it.toMp3 }.all { it.referer == "https://www.youtube.com/watch?v=dQw4w9WgXcQ" })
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
        val candidate = result.candidates.filter { !it.toMp3 }.single()
        assertTrue(candidate.isStream)
        assertEquals("https://example.test/master.m3u8", candidate.url)
        assertEquals("Test Video.ts", candidate.fileName)
        assertEquals("video/mp2t", candidate.mimeType)
    }

    @Test
    fun titleFallsBackToVideoWhenMissing() = runBlocking {
        // CHANGED (YouTube quality-list port): the first candidate is
        // now the paired 1080p row, with its quality-list label.
        val untitled = standardVideo().copy(title = null)
        val (analyzer, _) = analyzerWith(untitled)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals("video 1080p · MP4.mp4", result.candidates.filter { !it.toMp3 }[0].fileName)
        assertFalse(result.candidates.filter { !it.toMp3 }.isEmpty())
    }

    @Test
    fun videoOnlyStreamsFieldPairsWithAudio() = runBlocking {
        val video = ExtractedYouTubeVideo(
            title = "Test Video",
            durationSeconds = 600,
            isLive = false,
            videoStreams = emptyList(),
            audioStreams = listOf(audio("https://googlevideo.example/a128", 128_000)),
            hlsUrl = null,
            videoOnlyStreams = listOf(videoOnly("https://googlevideo.example/1080", 1080, 5_000_000)),
            rawVideoOnlyStreams = 1,
        )
        val (analyzer, _) = analyzerWith(video)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(2, result.candidates.filter { !it.toMp3 }.size)
        assertEquals("https://googlevideo.example/a128", result.candidates.filter { !it.toMp3 }[0].audioUrl)
        assertEquals("mp4", result.candidates.filter { !it.toMp3 }[0].mergeContainer)
        assertEquals("Test Video 1080p · MP4.mp4", result.candidates.filter { !it.toMp3 }[0].fileName)
    }

    @Test
    fun hlsVideoOnlyStreamsAreSkipped() = runBlocking {
        // The HLS video-only stream produces no video candidate; the
        // one audio-only row is still offered.
        val video = ExtractedYouTubeVideo(
            title = "Test Video",
            durationSeconds = 600,
            isLive = false,
            videoStreams = emptyList(),
            audioStreams = listOf(audio("https://googlevideo.example/a128", 128_000)),
            hlsUrl = null,
            videoOnlyStreams = listOf(
                videoOnly("https://googlevideo.example/1080", 1080, 5_000_000).copy(isHls = true),
            ),
            rawVideoOnlyStreams = 1,
        )
        val (analyzer, _) = analyzerWith(video)
        val result = analyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(1, result.candidates.filter { !it.toMp3 }.size)
        assertEquals("Test Video 128 kbps · M4A.m4a", result.candidates.filter { !it.toMp3 }.single().fileName)
        assertEquals(null, result.candidates.filter { !it.toMp3 }.single().mergeContainer)
    }

    @Test
    fun vp9WebmNeedsSdk29InTheAnalyzer() = runBlocking {
        val vp9 = YouTubeStreamOption(
            "https://googlevideo.example/vp9.webm", "video/webm", "webm", 1080, 5_000_000,
            isVideoOnly = true, codec = "vp09.00.10.08",
        )
        val opusAudio = audio("https://googlevideo.example/aopus", 96_000, "weba", "audio/webm")
        val video = ExtractedYouTubeVideo(
            title = "Test Video",
            durationSeconds = 600,
            isLive = false,
            videoStreams = emptyList(),
            audioStreams = listOf(opusAudio),
            hlsUrl = null,
            videoOnlyStreams = listOf(vp9),
            rawVideoOnlyStreams = 1,
        )
        val source28 = FakeSource(FakeSource.Behavior.Video(video))
        val analyzer28 = LinkAnalyzer(OkHttpClient(), source28, sdkInt = 28)
        val result28 = analyzer28.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        // Below SDK 29 the VP9/WebM row is hidden; only the
        // audio-only row remains.
        assertEquals(1, result28.candidates.filter { !it.toMp3 }.size)
        assertEquals(null, result28.candidates.filter { !it.toMp3 }.single().mergeContainer)

        val source29 = FakeSource(FakeSource.Behavior.Video(video))
        val analyzer29 = LinkAnalyzer(OkHttpClient(), source29, sdkInt = 29)
        val result = analyzer29.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals("Test Video 1080p · WEBM.webm", result.candidates.filter { !it.toMp3 }[0].fileName)
        assertEquals("webm", result.candidates.filter { !it.toMp3 }[0].mergeContainer)
    }
}
