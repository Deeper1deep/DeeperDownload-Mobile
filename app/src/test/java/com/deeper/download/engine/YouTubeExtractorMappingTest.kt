package com.deeper.download.engine

import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.YouTubeQualityList
import com.deeper.download.core.YouTubeStreamOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.Locale

/**
 * The NewPipe v0.27.1 API surface the extractor mapping relies on,
 * exercised with real NewPipe objects and no network.
 *
 * This guards the exact getters the mapping in
 * [NewPipeYouTubeSource] reads ([VideoStream.getCodec],
 * [AudioStream.getAudioTrackType], [ItagItem.getContentLength]) against
 * API drift, and pins the mapping decisions for metadata the API does
 * not expose (no auto-dub flag, no content length for most streams).
 * The mapping functions themselves are private to the source and need
 * a live extraction, so they are not called here; the shape they
 * produce is covered by [com.deeper.download.core.YouTubeQualityListTest].
 */
class YouTubeExtractorMappingTest {

    @Test
    fun videoStreamCodecComesFromItagItem() {
        val itag = ItagItem.getItag(137).apply { setCodec("avc1.640028") }
        val stream = VideoStream.Builder()
            .setId("137")
            .setContent("https://example.com/v.mp4", true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setIsVideoOnly(true)
            .setResolution("1080p")
            .setItagItem(itag)
            .build()
        assertEquals("avc1.640028", stream.codec)
        assertTrue(stream.isVideoOnly)
        assertEquals(DeliveryMethod.PROGRESSIVE_HTTP, stream.deliveryMethod)
        assertTrue(stream.isUrl)
    }

    @Test
    fun audioStreamCarriesTrackTypeAndLocale() {
        val itag = ItagItem.getItag(140).apply { setCodec("mp4a.40.2") }
        val stream = AudioStream.Builder()
            .setId("140")
            .setContent("https://example.com/a.m4a", true)
            .setMediaFormat(MediaFormat.M4A)
            .setAverageBitrate(128)
            .setAudioTrackId("en.1")
            .setAudioTrackName("English")
            .setAudioTrackType(AudioTrackType.ORIGINAL)
            .setAudioLocale(Locale("en"))
            .setItagItem(itag)
            .build()
        assertEquals("mp4a.40.2", stream.codec)
        assertEquals(AudioTrackType.ORIGINAL, stream.audioTrackType)
        assertEquals("en", stream.audioLocale?.toLanguageTag())
        assertEquals("en.1", stream.audioTrackId)
        assertEquals(128, stream.averageBitrate)
    }

    @Test
    fun dubbedTrackTypeIsExposedForDeprioritisation() {
        val stream = AudioStream.Builder()
            .setId("140")
            .setContent("https://example.com/a.m4a", true)
            .setMediaFormat(MediaFormat.M4A)
            .setAudioTrackType(AudioTrackType.DUBBED)
            .setItagItem(ItagItem.getItag(140))
            .build()
        assertEquals(AudioTrackType.DUBBED, stream.audioTrackType)
        // Auto-dubbed tracks map to the same DUBBED type (see
        // YoutubeParsingHelper.extractAudioTrackType); there is no
        // separate auto-dub flag to read.
    }

    @Test
    fun contentLengthUnknownByDefaultAndKeptWhenSet() {
        val unknown = ItagItem.getItag(137)
        assertEquals(ItagItem.CONTENT_LENGTH_UNKNOWN, unknown.contentLength)
        val known = ItagItem.getItag(137).apply { setContentLength(1_000_000L) }
        assertEquals(1_000_000L, known.contentLength)
        val nonPositive = ItagItem.getItag(137).apply { setContentLength(0) }
        assertEquals(ItagItem.CONTENT_LENGTH_UNKNOWN, nonPositive.contentLength)
    }

    @Test
    fun missingMetadataDefaultsAreRepresentedInTheModel() {
        // What the mapping stores when NewPipe reports nothing: codec
        // null, no language, neither original nor dubbed. The quality
        // list's documented fallback (rank between original and
        // dubbed) applies to exactly this shape.
        val option = YouTubeStreamOption(
            url = "https://example.com/a.m4a",
            height = 0,
            fps = 0,
            bitrate = 0,
            extension = "m4a",
            mimeType = "audio/mp4",
            isVideoOnly = false,
            isAudioOnly = true,
        )
        assertNull(option.codec)
        assertNull(option.audioLanguage)
        assertEquals(false, option.isDubbed)
        assertEquals(false, option.isOriginal)
        assertEquals(-1L, option.contentLength)
    }

    @Test
    fun videoOnlyStreamsFieldFeedsTheQualityList() {
        // The extractor populates ExtractedYouTubeVideo.videoOnlyStreams
        // from info.videoOnlyStreams; the quality list must see those
        // streams even when videoStreams is empty.
        val videoOnly = YouTubeStreamOption(
            url = "https://example.com/v.mp4",
            height = 1080,
            fps = 0,
            bitrate = 5_000_000,
            extension = "mp4",
            mimeType = "video/mp4",
            isVideoOnly = true,
            isAudioOnly = false,
            codec = "avc1.640028",
        )
        val audio = YouTubeStreamOption(
            url = "https://example.com/a.m4a",
            height = 0,
            fps = 0,
            bitrate = 128_000,
            extension = "m4a",
            mimeType = "audio/mp4",
            isVideoOnly = false,
            isAudioOnly = true,
            codec = "mp4a.40.2",
        )
        val video = ExtractedYouTubeVideo(
            title = "Test",
            durationSeconds = 600,
            isLive = false,
            videoStreams = emptyList(),
            audioStreams = listOf(audio),
            hlsUrl = null,
            videoOnlyStreams = listOf(videoOnly),
            rawVideoOnlyStreams = 1,
        )
        val rows = YouTubeQualityList.buildQualityList(video)
        assertEquals(1, rows.filterNot { it.isAudioOnly }.size)
        assertEquals("https://example.com/v.mp4", rows.first { !it.isAudioOnly }.url)
    }
}
