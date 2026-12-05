package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityOptionsTest {

    @Test
    fun labelsFromHeightThenBitrate() {
        assertEquals("1080p", qualityLabel(1080, 4_500_000))
        assertEquals("720p", qualityLabel(720, 0))
        assertEquals("2500 kbps", qualityLabel(0, 2_500_000))
        // A bitrate below 1000 bps is not a credible stream bitrate and
        // is omitted, never rounded up to a fabricated "1 kbps" (the
        // YouTube audio-table values that used to label every audio
        // stream "1 kbps"). Exactly 1000 bps is a genuine 1 kbps.
        assertEquals("", qualityLabel(0, 400))
        assertEquals("", qualityLabel(0, 999))
        assertEquals("1 kbps", qualityLabel(0, 1_000))
        assertEquals("", qualityLabel(0, 0))
    }

    @Test
    fun streamQualityLabelsAreHonest() {
        // Genuine resolution + frame rate for video; genuine bitrate +
        // format for audio; nothing invented when a value is missing.
        assertEquals("1080p · 60 fps", streamQualityLabel(1080, 60, 4_500_000, "video/mp4", "mp4", isAudioOnly = false))
        assertEquals("720p", streamQualityLabel(720, 0, 2_500_000, "video/mp4", "mp4", isAudioOnly = false))
        assertEquals("160 kbps · M4A", streamQualityLabel(0, 0, 160_000, "audio/mp4", "m4a", isAudioOnly = true))
        assertEquals("OPUS", streamQualityLabel(0, 0, 0, "audio/opus", "opus", isAudioOnly = true))
        assertEquals("M4A", streamQualityLabel(0, 0, 400, "audio/mp4", "m4a", isAudioOnly = true))
        assertEquals("", streamQualityLabel(0, 0, 0, null, null, isAudioOnly = false))
    }

    @Test
    fun sizeTextOnlyWhenKnown() {
        assertEquals("977 KB", qualitySizeText(1_000_000))
        assertNull(qualitySizeText(-1))
        assertNull(qualitySizeText(0))
    }

    @Test
    fun sortingIsBestFirstAndDedupes() {
        fun option(url: String, height: Int, bandwidth: Long) =
            QualityOption(url, height, bandwidth, estimatedBytes = -1)
        val sorted = sortQualities(
            listOf(
                option("https://x/360", 360, 800_000),
                option("https://x/1080", 1080, 4_500_000),
                option("https://x/720-slow", 720, 1_500_000),
                option("https://x/720-fast", 720, 2_200_000),
                option("https://x/1080", 1080, 4_500_000),
            ),
        )
        assertEquals(
            listOf("https://x/1080", "https://x/720-fast", "https://x/720-slow", "https://x/360"),
            sorted.map { it.url },
        )
    }
}
