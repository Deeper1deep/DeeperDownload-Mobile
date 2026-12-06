package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchInvalidTest {
    @Test
    fun validLinksAndPlainWordsAreNotInvalid() {
        val text = "hello world https://example.com/a.mp4 and https://files.org/b.zip, thanks"
        assertTrue(parseBatchInvalid(text).isEmpty())
    }

    @Test
    fun brokenLinksAreReportedInOrderWithoutRepeats() {
        val text = "https:// htp://example.com/x https://nodot https://nodot www.example"
        assertEquals(listOf("https://", "htp://example.com/x", "https://nodot", "www.example"), parseBatchInvalid(text))
    }

    @Test
    fun magnetLinksWithTrackerUrlsAreNotReported() {
        val text = "magnet:?xt=urn:btih:abc&tr=udp://tracker.example:80/announce"
        assertTrue(parseBatchInvalid(text).isEmpty())
    }

    @Test
    fun trailingSentencePunctuationIsIgnored() {
        assertEquals(listOf("https://nodot"), parseBatchInvalid("see (https://nodot)."))
    }

    @Test
    fun validAndInvalidNeverOverlap() {
        val text = "https://example.com/a https://bad htp://x.org/y"
        val valid = parseBatchInput(text).toSet()
        assertTrue(parseBatchInvalid(text).none { it in valid })
    }
}
