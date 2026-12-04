package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The YouTube capture fix: bitrate units, stream validation, replay
 * handling, and the rule that a video download is never audio-only.
 * Pure core rules, tested with hand-built extractor values — no network,
 * no live YouTube.
 */
class YouTubeCaptureFixTest {

    private fun combined(url: String, height: Int, bitrate: Int, extension: String = "mp4") =
        YouTubeStreamOption(url, "video/mp4", extension, height, bitrate, isVideoOnly = false)

    private fun videoOnly(url: String, height: Int, bitrate: Int) =
        YouTubeStreamOption(url, "video/mp4", "mp4", height, bitrate, isVideoOnly = true)

    private fun audio(url: String, bitrate: Int, extension: String = "m4a", mime: String = "audio/mp4") =
        YouTubeStreamOption(url, mime, extension, 0, bitrate, isVideoOnly = false)

    private fun video(
        videoStreams: List<YouTubeStreamOption> = emptyList(),
        audioStreams: List<YouTubeStreamOption> = emptyList(),
        durationSeconds: Long = 1610,
        isLive: Boolean = false,
        isPostLive: Boolean = false,
        hlsUrl: String? = null,
        title: String? = "HUGE ANNOUNCEMENT.",
    ) = ExtractedYouTubeVideo(title, durationSeconds, isLive, videoStreams, audioStreams, hlsUrl, isPostLive)

    // The reproduction: five audio-only itags whose average bitrates are
    // the extractor's kilobits-per-second table values. They must label
    // as real kbps values with real sizes — never "1 kbps" / 31.4 KB.
    @Test
    fun audioTableBitratesAreNormalisedToBitsPerSecond() {
        assertEquals(160_000, normalizeBitrateBps(160))
        assertEquals(128_000, normalizeBitrateBps(128))
        assertEquals(70_000, normalizeBitrateBps(70))
        assertEquals(50_000, normalizeBitrateBps(50))
        assertEquals(48_000, normalizeBitrateBps(48))
        // Bits-per-second values pass through unchanged: never double-scaled.
        assertEquals(160_000, normalizeBitrateBps(160_000))
        assertEquals(80052, normalizeBitrateBps(80052))
        assertEquals(0, normalizeBitrateBps(0))
        assertEquals(0, normalizeBitrateBps(-1))
        // The precise bitrate wins; the table value is only the fallback.
        assertEquals(129_000, audioBitrateBps(129_000, 128))
        assertEquals(160_000, audioBitrateBps(0, 160))
        assertEquals(0, audioBitrateBps(0, 0))
        assertEquals(0, audioBitrateBps(0, -1))
    }

    @Test
    fun reproductionAudioStreamsLabelAndSizeHonestly() {
        val presentation = YouTubeFormats.presentation(
            video(
                audioStreams = listOf(
                    audio("https://x/251", 160),
                    audio("https://x/140", 128),
                    audio("https://x/250", 70),
                    audio("https://x/249", 50),
                    audio("https://x/139", 48),
                ),
            ),
        )
        assertEquals(5, presentation.options.size)
        assertTrue(presentation.isAudioOnly)
        assertFalse(presentation.hasCombinedVideo)
        // The five reported sizes, recomputed honestly: 160 kbps × 1610 s,
        // 128 kbps × 1610 s, and so on — not 31.4 / 25.2 / 13.8 / 9.8 / 9.4 KB.
        assertEquals(listOf("160 kbps", "128 kbps", "70 kbps", "50 kbps", "48 kbps"), presentation.options.map { it.label })
        assertEquals(32_200_000L, presentation.options[0].estimatedBytes)
        assertEquals(25_760_000L, presentation.options[1].estimatedBytes)
        assertEquals(14_087_500L, presentation.options[2].estimatedBytes)
        assertEquals(10_062_500L, presentation.options[3].estimatedBytes)
        assertEquals(9_660_000L, presentation.options[4].estimatedBytes)
        assertTrue(presentation.options.all { it.isAudioOnly })
        assertNull(YouTubeFormats.defaultVideoOption(presentation.options))
    }

    @Test
    fun unreliableBitratesAreOmittedNotFabricated() {
        // Raw values below 1000 are the extractor table's kilobits, so 400 is 400 kbps.
        assertEquals(400_000, reliableBitrateBps(400))
        assertEquals(999_000, reliableBitrateBps(999))
        assertEquals(0, reliableBitrateBps(1))
        assertEquals(0, reliableBitrateBps(7))
        assertEquals(8000, reliableBitrateBps(8000))
        assertEquals(-1, YouTubeFormats.estimatedBytes(400, 1610))
        assertEquals(-1, YouTubeFormats.estimatedBytes(0, 1610))
        // A stream with an unreliable bitrate still survives, with its
        // bitrate omitted — it is not rejected for that.
        val presentation = YouTubeFormats.presentation(
            video(videoStreams = listOf(combined("https://x/360", 360, 5))),
        )
        assertEquals(1, presentation.options.size)
        assertEquals("360p", presentation.options[0].label)
        assertEquals(0, presentation.options[0].bitrate)
        assertEquals(-1, presentation.options[0].estimatedBytes)
    }

    @Test
    fun segmentAndManifestSizesNeverBecomeFileSizes() {
        // A tiny bitrate or a missing duration never produces a size.
        assertEquals(-1, YouTubeFormats.estimatedBytes(128_000, 0))
        assertEquals(-1, YouTubeFormats.estimatedBytes(128_000, -1))
        // A small legitimate file is kept, with its honest size.
        assertEquals(16_000L, YouTubeFormats.estimatedBytes(128_000, 1))
        val presentation = YouTubeFormats.presentation(
            video(videoStreams = listOf(combined("https://x/short", 360, 800_000)), durationSeconds = 2),
        )
        assertEquals(1, presentation.options.size)
        assertEquals(200_000L, presentation.options[0].estimatedBytes)
    }

    @Test
    fun storyboardsThumbnailsSegmentsAdsAndManifestsAreRejected() {
        val presentation = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(
                    combined("https://x/720", 720, 2_500_000),
                    // Storyboard / thumbnail image entries.
                    YouTubeStreamOption("https://i.ytimg.com/vi/abc/hqdefault.jpg", "image/jpeg", "jpg", 0, 0, false),
                    YouTubeStreamOption("https://x/storyboard.jpg?sigh=1", "image/jpeg", "jpg", 0, 0, false),
                    // A segment offered as if it were the file.
                    YouTubeStreamOption("https://x/seg-12.ts", "video/mp2t", "ts", 720, 2_500_000, false),
                    YouTubeStreamOption("https://x/chunk-3.m4s", "video/iso.segment", "m4s", 720, 2_500_000, false),
                    // A manifest offered as a direct file.
                    YouTubeStreamOption("https://x/master.m3u8", "application/x-mpegURL", "m3u8", 720, 0, false),
                    YouTubeStreamOption("https://x/manifest.mpd", "application/dash+xml", "mpd", 720, 0, false),
                    // An entry with no usable address, and one with an implausible height.
                    YouTubeStreamOption("", "video/mp4", "mp4", 720, 2_500_000, false),
                    YouTubeStreamOption("https://x/huge", "video/mp4", "mp4", 99999, 2_500_000, false),
                ),
                audioStreams = listOf(
                    audio("https://x/a128", 128_000),
                    // An audio entry carrying a video MIME type.
                    YouTubeStreamOption("https://x/bad", "video/mp4", "mp4", 0, 128_000, false),
                ),
            ),
        )
        assertEquals(listOf("https://x/720", "https://x/a128"), presentation.options.map { it.url })
        assertEquals(2, presentation.rejectedByCategory[YouTubeRejectionReason.IMAGE_OR_STORYBOARD])
        assertEquals(2, presentation.rejectedByCategory[YouTubeRejectionReason.SEGMENT_AS_FILE])
        assertEquals(2, presentation.rejectedByCategory[YouTubeRejectionReason.UNSUPPORTED_MANIFEST])
        assertEquals(1, presentation.rejectedByCategory[YouTubeRejectionReason.BLANK_URL])
        assertEquals(1, presentation.rejectedByCategory[YouTubeRejectionReason.IMPLAUSIBLE_METADATA])
        assertEquals(1, presentation.rejectedByCategory[YouTubeRejectionReason.MIME_MISMATCH])
        assertEquals(1, presentation.validatedVideo)
        assertEquals(1, presentation.validatedAudio)
    }

    @Test
    fun normalVideoKeepsThumbnailsOutAndCombinedFirst() {
        val presentation = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(
                    combined("https://x/360", 360, 800_000),
                    combined("https://x/720", 720, 2_500_000),
                    videoOnly("https://x/1080", 1080, 5_000_000),
                ),
                audioStreams = listOf(audio("https://x/a128", 128_000)),
            ),
        )
        assertTrue(presentation.hasCombinedVideo)
        assertFalse(presentation.isAudioOnly)
        assertEquals("https://x/720", YouTubeFormats.defaultVideoOption(presentation.options)?.url)
        assertEquals(listOf("https://x/720", "https://x/360", "https://x/a128", "https://x/1080"), presentation.options.map { it.url })
        assertFalse(YouTubeFormats.needsHlsPresentation(presentation))
    }

    @Test
    fun finishedReplayIsNotRejectedAndHlsIsOfferedWithoutCombinedVideo() {
        // A just-ended POST_LIVE replay with only DASH-style absence of
        // progressive video: audio survives, HLS is offered, and the
        // presentation is audio-only until HLS is added by the caller.
        val replay = video(
            audioStreams = listOf(audio("https://x/a160", 160)),
            isPostLive = true,
            hlsUrl = "https://example.test/hls_playlist.m3u8",
        )
        assertTrue(replay.isPostLive)
        assertFalse(replay.isLive)
        val presentation = YouTubeFormats.presentation(replay)
        assertEquals(1, presentation.options.size)
        assertTrue(presentation.isAudioOnly)
        assertTrue(YouTubeFormats.needsHlsPresentation(presentation))
        assertEquals("https://example.test/hls_playlist.m3u8", presentation.hlsUrl)
        // A missing or zero duration does not reject the replay.
        val noDuration = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(combined("https://x/720", 720, 2_500_000)),
                durationSeconds = 0,
                isPostLive = true,
            ),
        )
        assertEquals(1, noDuration.options.size)
        assertEquals(-1, noDuration.options[0].estimatedBytes)
    }

    @Test
    fun hlsPresentationIsNotOfferedWhenCombinedVideoExists() {
        val presentation = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(combined("https://x/720", 720, 2_500_000)),
                hlsUrl = "https://example.test/master.m3u8",
            ),
        )
        assertFalse(YouTubeFormats.needsHlsPresentation(presentation))
    }

    @Test
    fun emptyExtractionHasNoDownloadableOption() {
        val presentation = YouTubeFormats.presentation(video())
        assertFalse(presentation.hasDownloadable)
        assertEquals(0, presentation.options.size)
        assertNull(YouTubeFormats.defaultVideoOption(presentation.options))
        assertFalse(YouTubeFormats.needsHlsPresentation(presentation))
    }

    @Test
    fun duplicateStreamsAreListedOnce() {
        val presentation = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(
                    combined("https://x/720a", 720, 2_500_000),
                    combined("https://x/720b", 720, 2_500_000),
                ),
            ),
        )
        assertEquals(1, presentation.options.size)
        assertEquals(1, presentation.rejectedByCategory[YouTubeRejectionReason.DUPLICATE])
        // The same height and bitrate at a different frame rate is a
        // distinct quality, not a duplicate.
        val fpsDistinct = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(
                    YouTubeStreamOption("https://x/1080p30", "video/mp4", "mp4", 1080, 5_000_000, false, fps = 30),
                    YouTubeStreamOption("https://x/1080p60", "video/mp4", "mp4", 1080, 5_000_000, false, fps = 60),
                ),
            ),
        )
        assertEquals(2, fpsDistinct.options.size)
        assertNull(fpsDistinct.rejectedByCategory[YouTubeRejectionReason.DUPLICATE])
    }

    @Test
    fun fpsIsKeptOnlyWhenGenuine() {
        assertEquals(60, fpsOf(60))
        assertEquals(0, fpsOf(0))
        assertEquals(0, fpsOf(-1))
        assertEquals(0, fpsOf(1000))
        val presentation = YouTubeFormats.presentation(
            video(
                videoStreams = listOf(
                    YouTubeStreamOption("https://x/1080", "video/mp4", "mp4", 1080, 5_000_000, false, fps = 60),
                    YouTubeStreamOption("https://x/720", "video/mp4", "mp4", 720, 2_500_000, false, fps = -1),
                ),
            ),
        )
        assertEquals(60, presentation.options.first { it.height == 1080 }.fps)
        assertEquals(0, presentation.options.first { it.height == 720 }.fps)
    }

    @Test
    fun youTubePageTitlesAreCleanedForFilenames() {
        assertEquals("HUGE ANNOUNCEMENT.", cleanYouTubePageTitle("HUGE ANNOUNCEMENT. - YouTube"))
        assertEquals("HUGE ANNOUNCEMENT.", cleanYouTubePageTitle("HUGE ANNOUNCEMENT. – YouTube"))
        assertEquals("HUGE ANNOUNCEMENT.", cleanYouTubePageTitle("HUGE ANNOUNCEMENT. — YouTube"))
        assertEquals("HUGE ANNOUNCEMENT.", cleanYouTubePageTitle("HUGE ANNOUNCEMENT. | YouTube"))
        assertEquals("HUGE ANNOUNCEMENT.", cleanYouTubePageTitle("  HUGE ANNOUNCEMENT. - YouTube  "))
        assertNull(cleanYouTubePageTitle(null))
        assertNull(cleanYouTubePageTitle(""))
        assertNull(cleanYouTubePageTitle("   "))
        assertNull(cleanYouTubePageTitle(" - YouTube"))
        assertEquals("A - B", cleanYouTubePageTitle("A - B - YouTube"))
    }
}
