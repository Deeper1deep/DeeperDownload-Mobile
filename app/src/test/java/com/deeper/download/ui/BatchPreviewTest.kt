package com.deeper.download.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchPreviewTest {
    @Test
    fun emptyTextHasNoLinks() {
        val preview = buildBatchPreview("", emptyList())
        assertTrue(preview.fresh.isEmpty())
        assertTrue(preview.duplicates.isEmpty())
        assertEquals(0, preview.total)
    }

    @Test
    fun textWithoutLinksHasNoLinks() {
        val preview = buildBatchPreview("just some words, no links at all", emptyList())
        assertEquals(0, preview.total)
    }

    @Test
    fun linksAreFoundInOrderAndDeduped() {
        val preview = buildBatchPreview(
            "get https://a.com/1.zip and http://b.com/2.mp4\nhttps://a.com/1.zip again",
            emptyList(),
        )
        assertEquals(listOf("https://a.com/1.zip", "http://b.com/2.mp4"), preview.fresh)
        assertTrue(preview.duplicates.isEmpty())
        assertEquals(2, preview.total)
    }

    @Test
    fun existingLinksAreSplitOutAsDuplicates() {
        val preview = buildBatchPreview(
            "https://a.com/1.zip\nhttps://b.com/2.mp4",
            listOf("https://a.com/1.zip"),
        )
        assertEquals(listOf("https://b.com/2.mp4"), preview.fresh)
        assertEquals(listOf("https://a.com/1.zip"), preview.duplicates)
        assertEquals(2, preview.total)
    }

    @Test
    fun spellingDifferencesStillCountAsDuplicates() {
        val preview = buildBatchPreview(
            "HTTPS://A.COM/1.zip#part",
            listOf("https://a.com/1.zip"),
        )
        assertTrue(preview.fresh.isEmpty())
        assertEquals(1, preview.duplicates.size)
    }

    @Test
    fun everythingDuplicateLeavesNothingFresh() {
        val preview = buildBatchPreview(
            "https://a.com/1.zip",
            listOf("https://a.com/1.zip", "https://other.com/x"),
        )
        assertTrue(preview.fresh.isEmpty())
        assertEquals(1, preview.total)
    }
}

class BatchPreviewInvalidTest {
    @Test
    fun invalidLinksAreCountedSeparatelyAndNeverInTotal() {
        val preview = buildBatchPreview(
            "https://example.com/a https://bad htp://x.org/y",
            existingUrls = emptyList(),
        )
        org.junit.Assert.assertEquals(listOf("https://example.com/a"), preview.fresh)
        org.junit.Assert.assertEquals(listOf("https://bad", "htp://x.org/y"), preview.invalid)
        org.junit.Assert.assertEquals(1, preview.total)
    }
}
