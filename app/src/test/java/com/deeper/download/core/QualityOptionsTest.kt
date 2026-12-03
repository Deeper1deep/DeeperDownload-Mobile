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
        assertEquals("1 kbps", qualityLabel(0, 400))
        assertEquals("", qualityLabel(0, 0))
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
