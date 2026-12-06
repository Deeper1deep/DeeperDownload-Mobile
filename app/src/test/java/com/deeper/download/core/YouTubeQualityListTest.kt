package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quality list: dedup, sorting, audio pairing and sizes. No
 * network, no NewPipe: inputs are hand-built extractions in exactly
 * the shape the extractor mapping produces (see
 * YouTubeExtractorMappingTest for the mapping side).
 */
class YouTubeQualityListTest {

    private fun videoStream(
        url: String,
        height: Int,
        fps: Int = 0,
        bitrate: Int = 0,
        extension: String = "mp4",
        mimeType: String = "video/mp4",
        isVideoOnly: Boolean = true,
        codec: String? = null,
        contentLength: Long = -1,
        isHls: Boolean = false,
    ) = YouTubeStreamOption(
        url = url,
        height = height,
        fps = fps,
        bitrate = bitrate,
        extension = extension,
        mimeType = mimeType,
        isVideoOnly = isVideoOnly,
        codec = codec,
        contentLength = contentLength,
        isHls = isHls,
    )

    private fun audioStream(
        url: String,
        bitrate: Int = 0,
        extension: String = "m4a",
        mimeType: String = "audio/mp4",
        codec: String? = null,
        language: String? = null,
        isDubbed: Boolean = false,
        isOriginal: Boolean = false,
        contentLength: Long = -1,
    ) = YouTubeStreamOption(
        url = url,
        height = 0,
        fps = 0,
        bitrate = bitrate,
        extension = extension,
        mimeType = mimeType,
        isVideoOnly = false,
        codec = codec,
        audioLanguage = language,
        isDubbed = isDubbed,
        isOriginal = isOriginal,
        contentLength = contentLength,
    )

    private fun video(
        videoStreams: List<YouTubeStreamOption> = emptyList(),
        videoOnlyStreams: List<YouTubeStreamOption> = emptyList(),
        audioStreams: List<YouTubeStreamOption> = emptyList(),
        durationSeconds: Long = 600,
        rawVideoOnlyStreams: Int = 0,
    ) = ExtractedYouTubeVideo(
        title = "Test",
        durationSeconds = durationSeconds,
        isLive = false,
        videoStreams = videoStreams,
        audioStreams = audioStreams,
        hlsUrl = null,
        videoOnlyStreams = videoOnlyStreams,
        rawVideoOnlyStreams = rawVideoOnlyStreams,
    )

    private fun m4a(url: String = "https://example.com/a.m4a", bitrate: Int = 128_000, contentLength: Long = -1) =
        audioStream(url, bitrate = bitrate, codec = "mp4a.40.2", contentLength = contentLength)

    private fun opus(url: String = "https://example.com/a.webm", bitrate: Int = 96_000) =
        audioStream(url, bitrate = bitrate, extension = "weba", mimeType = "audio/webm", codec = "opus")

    // ------------------------------------------------------------------ codec

    @Test
    fun theRowCarriesTheCodecOnlyWhenTheExtractorNamedIt() {
        val rows = YouTubeQualityList.buildQualityList(
            video(
                videoOnlyStreams = listOf(
                    videoStream("https://example.com/named.mp4", 1080, codec = "avc1.640028"),
                    videoStream("https://example.com/unnamed.mp4", 720),
                ),
                audioStreams = listOf(m4a()),
            ),
            sdkInt = 34,
        )
        assertEquals("h264", rows.first { it.height == 1080 }.videoCodec)
        assertEquals(null, rows.first { it.height == 720 }.videoCodec)
    }

    // ------------------------------------------------------------------ dedup

    @Test
    fun thirtyNearDuplicatesCollapseToOneRow() {
        val streams = (1..30).map { i ->
            videoStream("https://example.com/v$i.mp4", height = 1080, bitrate = 1_000_000 + i * 100_000)
        }
        val rows = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = listOf(m4a())))
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(1, videoRows.size)
        // The first row after sorting (highest bitrate) is kept.
        assertEquals("https://example.com/v30.mp4", videoRows.single().url)
    }

    @Test
    fun sameHeightFpsAndContainerIsOneRow() {
        val streams = listOf(
            videoStream("https://example.com/v1.mp4", height = 720, fps = 30, bitrate = 2_000_000),
            videoStream("https://example.com/v2.mp4", height = 720, fps = 25, bitrate = 2_500_000),
        )
        val rows = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = listOf(m4a())))
        assertEquals(1, rows.filterNot { it.isAudioOnly }.size)
    }

    @Test
    fun fpsAbove30StayDistinct() {
        val streams = listOf(
            videoStream("https://example.com/v30.mp4", height = 1080, fps = 30, bitrate = 5_000_000),
            videoStream("https://example.com/v60.mp4", height = 1080, fps = 60, bitrate = 8_000_000),
        )
        val rows = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = listOf(m4a())))
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(2, videoRows.size)
        assertEquals(listOf("1080p · 60 fps · MP4", "1080p · 30 fps · MP4"), videoRows.map { it.label })
        assertEquals(listOf("1080p[60]|MP4", "1080p|MP4"), videoRows.map { it.sourceKey })
    }

    @Test
    fun fps30And25NormaliseToOneRow() {
        val streams = listOf(
            videoStream("https://example.com/v30.mp4", height = 1080, fps = 30, bitrate = 5_000_000),
            videoStream("https://example.com/v25.mp4", height = 1080, fps = 25, bitrate = 4_000_000),
        )
        val rows = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = listOf(m4a())))
        assertEquals(1, rows.filterNot { it.isAudioOnly }.size)
    }

    @Test
    fun resolutionsStaySeparate() {
        val streams = listOf(
            videoStream("https://example.com/v720.mp4", height = 720),
            videoStream("https://example.com/v1080.mp4", height = 1080),
        )
        val rows = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = listOf(m4a())))
        assertEquals(listOf(1080, 720), rows.filterNot { it.isAudioOnly }.map { it.height })
    }

    @Test
    fun containersStaySeparate() {
        val streams = listOf(
            videoStream("https://example.com/v.mp4", height = 1080, codec = "avc1.640028", mimeType = "video/mp4"),
            videoStream("https://example.com/v.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08"),
        )
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = streams, audioStreams = listOf(m4a(), opus())),
            sdkInt = 34,
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(2, videoRows.size)
        assertEquals(listOf("MP4", "WEBM"), videoRows.map { it.mergeContainer?.uppercase() })
    }

    @Test
    fun combinedListedAndSortedWithPaired() {
        val combined = videoStream("https://example.com/c720.mp4", height = 720, bitrate = 2_500_000, isVideoOnly = false)
        val paired = videoStream("https://example.com/v1080.mp4", height = 1080, bitrate = 5_000_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoStreams = listOf(combined), videoOnlyStreams = listOf(paired), audioStreams = listOf(m4a())),
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(listOf(1080, 720), videoRows.map { it.height })
        assertTrue(videoRows[1].isCombined)
        assertEquals("720p|MP4+A", videoRows[1].sourceKey)
    }

    @Test
    fun combinedBeatsPairedForSameQualityAndContainer() {
        val combined = videoStream("https://example.com/c.mp4", height = 1080, bitrate = 3_000_000, isVideoOnly = false)
        val paired = videoStream("https://example.com/v.mp4", height = 1080, bitrate = 5_000_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoStreams = listOf(combined), videoOnlyStreams = listOf(paired), audioStreams = listOf(m4a())),
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(1, videoRows.size)
        assertEquals("https://example.com/c.mp4", videoRows.single().url)
        assertTrue(videoRows.single().isCombined)
    }

    // ------------------------------------------------------------------ codec rank / SDK gates

    @Test
    fun h264SortsBeforeVp9AtSameHeight() {
        val streams = listOf(
            videoStream("https://example.com/vp9.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08"),
            videoStream("https://example.com/h264.mp4", height = 1080, codec = "avc1.640028"),
        )
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = streams, audioStreams = listOf(m4a(), opus())),
            sdkInt = 34,
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(listOf("https://example.com/h264.mp4", "https://example.com/vp9.webm"), videoRows.map { it.url })
    }

    @Test
    fun vp9SortsBeforeAv1AtSameHeight() {
        val streams = listOf(
            videoStream("https://example.com/av1.mp4", height = 1080, codec = "av01.0.08M.08"),
            videoStream("https://example.com/vp9.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08"),
        )
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = streams, audioStreams = listOf(m4a(), opus())),
            sdkInt = 34,
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(listOf("https://example.com/vp9.webm", "https://example.com/av1.mp4"), videoRows.map { it.url })
        assertEquals("1080p · MP4 AV1", videoRows[1].label)
    }

    @Test
    fun av1SpecialRowOnlyForMp4Output() {
        val av1 = videoStream("https://example.com/av1.mp4", height = 1080, codec = "av01.0.08M.08")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(av1), audioStreams = listOf(m4a())),
            sdkInt = 34,
        )
        val videoRows = rows.filterNot { it.isAudioOnly }
        assertEquals(1, videoRows.size)
        assertEquals("1080p|MP4 AV1", videoRows.single().sourceKey)
        // AV1 with Opus only has no mergeable pair: no row at all.
        val opusOnly = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(av1), audioStreams = listOf(opus())),
            sdkInt = 34,
        )
        assertTrue(opusOnly.none { !it.isAudioOnly })
    }

    @Test
    fun av1HiddenBelowSdk34() {
        val av1 = videoStream("https://example.com/av1.mp4", height = 1080, codec = "av01.0.08M.08")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(av1), audioStreams = listOf(m4a())),
            sdkInt = 33,
        )
        assertTrue(rows.none { !it.isAudioOnly })
    }

    @Test
    fun vp9WebmHiddenBelowSdk29() {
        val vp9 = videoStream("https://example.com/vp9.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(vp9), audioStreams = listOf(opus())),
            sdkInt = 28,
        )
        assertTrue(rows.none { !it.isAudioOnly })
        val shown = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(vp9), audioStreams = listOf(opus())),
            sdkInt = 29,
        )
        assertEquals(1, shown.filterNot { it.isAudioOnly }.size)
    }

    @Test
    fun unsupportedCodecHidden() {
        val hevc = videoStream("https://example.com/hevc.mp4", height = 1080, codec = "hev1.1.6.L120.90")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(hevc), audioStreams = listOf(m4a())),
        )
        assertTrue(rows.none { !it.isAudioOnly })
    }

    @Test
    fun noCompatibleAudioMeansNoVideoRow() {
        // H.264 video with only Opus audio: the matrix has no H.264+Opus merge.
        val h264 = videoStream("https://example.com/v.mp4", height = 1080, codec = "avc1.640028")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(h264), audioStreams = listOf(opus())),
        )
        assertTrue(rows.none { !it.isAudioOnly })
    }

    @Test
    fun hlsVideoOnlySkipped() {
        val hls = videoStream("https://example.com/v.mp4", height = 1080, isHls = true)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(hls), audioStreams = listOf(m4a())),
        )
        assertTrue(rows.none { !it.isAudioOnly })
    }

    @Test
    fun deterministicAcrossInputShuffles() {
        val streams = (1..12).map { i ->
            videoStream("https://example.com/v$i.mp4", height = 360 + (i % 4) * 360, bitrate = 1_000_000 + i * 500_000)
        }
        val audios = listOf(m4a(), opus(), m4a("https://example.com/b.m4a", bitrate = 64_000))
        val first = YouTubeQualityList.buildQualityList(video(videoOnlyStreams = streams, audioStreams = audios))
        repeat(5) {
            val shuffled = YouTubeQualityList.buildQualityList(
                video(videoOnlyStreams = streams.shuffled(), audioStreams = audios.shuffled()),
            )
            assertEquals(first.map { it.sourceKey to it.url }, shuffled.map { it.sourceKey to it.url })
        }
    }

    // ------------------------------------------------------------------ audio-only row

    @Test
    fun exactlyOneAudioOnlyRowLast() {
        val rows = YouTubeQualityList.buildQualityList(
            video(
                videoOnlyStreams = listOf(videoStream("https://example.com/v.mp4", height = 1080)),
                audioStreams = listOf(m4a(), opus(), m4a("https://example.com/b.m4a", bitrate = 64_000)),
            ),
        )
        val audioRows = rows.filter { it.isAudioOnly }
        assertEquals(1, audioRows.size)
        assertEquals(rows.last(), audioRows.single())
        assertEquals("audio|M4A", audioRows.single().sourceKey)
        assertEquals("128 kbps · M4A", audioRows.single().label)
    }

    // ------------------------------------------------------------------ pairing

    @Test
    fun originalBeatsDubbedDespiteLowerBitrate() {
        val original = m4a("https://example.com/orig.m4a", bitrate = 96_000).copy(isOriginal = true, audioLanguage = "en")
        val dubbed = m4a("https://example.com/dub.m4a", bitrate = 192_000).copy(isDubbed = true, audioLanguage = "ar")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(videoStream("https://example.com/v.mp4", height = 1080)), audioStreams = listOf(dubbed, original)),
        )
        assertEquals("https://example.com/orig.m4a", rows.first { !it.isAudioOnly }.audioUrl)
    }

    @Test
    fun autoDubbedDeprioritisedBelowUnknown() {
        val unknown = m4a("https://example.com/unk.m4a", bitrate = 96_000)
        val dubbed = m4a("https://example.com/dub.m4a", bitrate = 192_000).copy(isDubbed = true)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(videoStream("https://example.com/v.mp4", height = 1080)), audioStreams = listOf(dubbed, unknown)),
        )
        assertEquals("https://example.com/unk.m4a", rows.first { !it.isAudioOnly }.audioUrl)
    }

    @Test
    fun bitrateWinsWithinLanguagePreference() {
        val low = m4a("https://example.com/low.m4a", bitrate = 96_000).copy(isOriginal = true)
        val high = m4a("https://example.com/high.m4a", bitrate = 192_000).copy(isOriginal = true)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(videoStream("https://example.com/v.mp4", height = 1080)), audioStreams = listOf(low, high)),
        )
        assertEquals("https://example.com/high.m4a", rows.first { !it.isAudioOnly }.audioUrl)
    }

    @Test
    fun mp4VideoPairsM4aNotOpus() {
        val h264 = videoStream("https://example.com/v.mp4", height = 1080, codec = "avc1.640028")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(h264), audioStreams = listOf(opus(), m4a())),
        )
        val row = rows.single { !it.isAudioOnly }
        assertEquals("https://example.com/a.m4a", row.audioUrl)
        assertEquals("mp4", row.mergeContainer)
    }

    @Test
    fun webmVideoPairsOpusNotM4a() {
        val vp9 = videoStream("https://example.com/v.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(vp9), audioStreams = listOf(m4a(), opus())),
            sdkInt = 34,
        )
        val row = rows.single { !it.isAudioOnly }
        assertEquals("https://example.com/a.webm", row.audioUrl)
        assertEquals("webm", row.mergeContainer)
    }

    @Test
    fun crossFamilyPairNeverMerges() {
        // VP9 video with only AAC audio: the second (cross-family)
        // iteration exists in pairVideo, but the merge matrix rejects
        // VP9+AAC, so no row is produced.
        val vp9 = videoStream("https://example.com/v.webm", height = 1080, extension = "webm", mimeType = "video/webm", codec = "vp09.00.10.08")
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(vp9), audioStreams = listOf(m4a())),
            sdkInt = 34,
        )
        assertTrue(rows.none { !it.isAudioOnly })
    }

    @Test
    fun missingLanguageMetadataUsesDocumentedFallback() {
        // No track type anywhere: rank 1 for all, bitrate decides.
        val low = m4a("https://example.com/low.m4a", bitrate = 96_000)
        val high = m4a("https://example.com/high.m4a", bitrate = 192_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(videoStream("https://example.com/v.mp4", height = 1080)), audioStreams = listOf(low, high)),
        )
        assertEquals("https://example.com/high.m4a", rows.first { !it.isAudioOnly }.audioUrl)
    }

    // ------------------------------------------------------------------ labels and sizes

    @Test
    fun labelsCarryTierSuffixes() {
        val streams = listOf(
            videoStream("https://example.com/v1440.mp4", height = 1440, isVideoOnly = false),
            videoStream("https://example.com/v2160.mp4", height = 2160, isVideoOnly = false),
            videoStream("https://example.com/v4320.mp4", height = 4320, isVideoOnly = false),
        )
        val rows = YouTubeQualityList.buildQualityList(video(videoStreams = streams, audioStreams = listOf(m4a())))
        assertEquals(
            listOf("4320p · 8K · MP4", "2160p · 4K · MP4", "1440p · 2K · MP4"),
            rows.filterNot { it.isAudioOnly }.map { it.label },
        )
    }

    @Test
    fun pairedSizeIsVideoPlusAudio() {
        val v = videoStream("https://example.com/v.mp4", height = 1080, contentLength = 1_000_000)
        val a = m4a(contentLength = 200_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(v), audioStreams = listOf(a)),
        )
        assertEquals(1_200_000L, rows.first { !it.isAudioOnly }.estimatedBytes)
    }

    @Test
    fun unknownSizeStaysUnknown() {
        val v = videoStream("https://example.com/v.mp4", height = 1080, bitrate = 0)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(v), audioStreams = listOf(m4a(bitrate = 0))),
        )
        assertEquals(-1L, rows.first { !it.isAudioOnly }.estimatedBytes)
    }

    @Test
    fun combinedSizeIsNotDoubleCounted() {
        val combined = videoStream("https://example.com/c.mp4", height = 720, isVideoOnly = false, contentLength = 500_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoStreams = listOf(combined), audioStreams = listOf(m4a(contentLength = 200_000))),
        )
        assertEquals(500_000L, rows.single { !it.isAudioOnly }.estimatedBytes)
    }

    @Test
    fun bitrateDurationEstimatesSize() {
        val v = videoStream("https://example.com/v.mp4", height = 1080, bitrate = 2_000_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(v), audioStreams = listOf(m4a(bitrate = 128_000)), durationSeconds = 60),
        )
        // Video 2,000,000 bps × 60 s / 8 = 15,000,000; audio 128,000 × 60 / 8 = 960,000.
        assertEquals(15_960_000L, rows.first { !it.isAudioOnly }.estimatedBytes)
    }

    @Test
    fun missingDurationFabricatesNothing() {
        val v = videoStream("https://example.com/v.mp4", height = 1080, bitrate = 2_000_000)
        val rows = YouTubeQualityList.buildQualityList(
            video(videoOnlyStreams = listOf(v), audioStreams = listOf(m4a(bitrate = 128_000)), durationSeconds = 0),
        )
        assertEquals(-1L, rows.first { !it.isAudioOnly }.estimatedBytes)
    }
}
