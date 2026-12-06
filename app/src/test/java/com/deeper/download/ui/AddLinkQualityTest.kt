package com.deeper.download.ui

import com.deeper.download.engine.Candidate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddLinkQualityTest {
    private fun cand(url: String, key: String? = null, page: String? = null) = Candidate(
        url = url, fileName = "$url.mp4", mimeType = "video/mp4", sizeBytes = -1,
        announcesRanges = false, validator = null, sourceKey = key, sourcePage = page,
    )

    @Test
    fun severalQualitiesOfOneVideoAreAChoice() {
        val list = listOf(cand("a", "720", "p"), cand("b", "360", "p"))
        assertTrue(isQualityChoice(list))
    }

    @Test
    fun singleCandidateIsNotAChoice() {
        assertFalse(isQualityChoice(listOf(cand("a", "720", "p"))))
    }

    @Test
    fun differentFilesOnAPageAreNotAChoice() {
        assertFalse(isQualityChoice(listOf(cand("a"), cand("b"))))
    }

    @Test
    fun mixedPagesOrMissingKeysAreNotAChoice() {
        assertFalse(isQualityChoice(listOf(cand("a", "720", "p1"), cand("b", "360", "p2"))))
        assertFalse(isQualityChoice(listOf(cand("a", "720", "p"), cand("b", null, "p"))))
    }
}
