package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeSheetLayoutTest {

    private fun video(height: Int, fps: Int = 30, container: String = "mp4", codec: String? = "h264") =
        SheetChoice(height, fps, container, codec, isAudioOnly = false, isDirectFile = true, isDownloadable = true)

    private val audio = SheetChoice(0, 0, "m4a", null, isAudioOnly = true, isDirectFile = true, isDownloadable = true)
    private val hls = SheetChoice(0, 0, null, null, isAudioOnly = false, isDirectFile = false, isDownloadable = true)

    private fun layout(vararg items: SheetChoice) = layoutYouTubeSheet(items.toList()) { it }

    /** The list from the reported screen: every height in several containers and codecs. */
    @Test
    fun oneRecommendedRowPerStandardHeightAndTheRestUnderMoreFormats() {
        val items = listOf(
            video(1080, 60, "webm", "vp9"), video(1080, 60), video(1080, 60, "mp4", "av1"),
            video(720, 60, "mp4", "av1"), video(720, 60), video(720, 60, "webm", "vp9"),
            video(480), video(480, container = "webm", codec = "vp9"),
            video(360), video(360, container = "webm", codec = "vp9"),
            video(240), video(240, container = "webm", codec = "vp9"),
            video(144), video(144, container = "webm", codec = "vp9"),
            audio, hls,
        )
        val result = layoutYouTubeSheet(items) { it }

        assertEquals(listOf(1080, 720, 480, 360, 240), result.recommended.map { it.height })
        assertTrue(result.recommended.all { it.videoCodec == "h264" })
        assertEquals(5, result.videoCount)
        assertEquals(9, result.moreFormats.size)
        assertEquals(2, result.moreFormats.count { it.height == 144 })
        assertEquals(listOf(audio), result.audio)
        assertEquals(listOf(hls), result.advanced)
    }

    @Test
    fun theHigherFrameRateWinsOverThePreferredCodec() {
        val fast = video(720, 60, "webm", "vp9")
        val slow = video(720, 30)
        val result = layout(slow, fast)
        assertEquals(listOf(fast), result.recommended)
        assertEquals(listOf(slow), result.moreFormats)
    }

    @Test
    fun heightsAboveTheStandardOnesGoUnderMoreFormats() {
        val result = layout(video(2160, 60, "webm", "vp9"), video(1080))
        assertEquals(listOf(1080), result.recommended.map { it.height })
        assertEquals(listOf(2160), result.moreFormats.map { it.height })
    }

    @Test
    fun aVideoWithNoStandardHeightStillHasAMainList() {
        val result = layout(video(144), video(144, container = "webm", codec = "vp9"))
        assertEquals(1, result.recommended.size)
        assertEquals(1, result.moreFormats.size)
    }

    @Test
    fun rowsThatCannotBeDownloadedAreHidden() {
        val result = layout(video(1080).copy(isDownloadable = false), video(720))
        assertEquals(listOf(720), result.recommended.map { it.height })
        assertTrue(result.moreFormats.isEmpty())
    }

    @Test
    fun theHlsFallbackIsNeverAVideoRow() {
        val result = layout(audio, hls)
        assertTrue(result.recommended.isEmpty())
        assertTrue(result.moreFormats.isEmpty())
        assertEquals(listOf(hls), result.advanced)
    }

    @Test
    fun formatLineShowsOnlyWhatIsKnown() {
        assertEquals("MP4 · H.264", sheetFormatLine("mp4", "h264"))
        assertEquals("WebM · VP9", sheetFormatLine("webm", "vp9"))
        assertEquals("MP4 · AV1", sheetFormatLine("mp4", "av1"))
        assertEquals("MP4", sheetFormatLine("mp4", null))
        assertEquals("", sheetFormatLine(null, null))
    }
}
