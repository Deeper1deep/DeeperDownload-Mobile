package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipboardOfferTest {

    @Test
    fun plainUrlIsOffered() {
        assertEquals("https://example.com/file.zip", clipboardOfferLink("https://example.com/file.zip", null))
    }

    @Test
    fun urlInsideTextIsOffered() {
        assertEquals(
            "https://example.com/file.zip",
            clipboardOfferLink("get it here: https://example.com/file.zip now", null),
        )
    }

    @Test
    fun magnetLinkIsOffered() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(magnet, clipboardOfferLink(magnet, null))
    }

    @Test
    fun sameLinkIsNotOfferedTwice() {
        assertNull(clipboardOfferLink("https://example.com/file.zip", "https://example.com/file.zip"))
    }

    @Test
    fun differentLinkIsOfferedEvenAfterAnEarlierOffer() {
        assertEquals(
            "https://example.com/other.zip",
            clipboardOfferLink("https://example.com/other.zip", "https://example.com/file.zip"),
        )
    }

    @Test
    fun noLinkNoOffer() {
        assertNull(clipboardOfferLink("just some copied text", null))
        assertNull(clipboardOfferLink("", null))
        assertNull(clipboardOfferLink(null, null))
    }
}
