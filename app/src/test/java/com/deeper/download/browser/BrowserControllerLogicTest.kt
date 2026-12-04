package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserControllerLogicTest {
    @Test
    fun pageDocumentKeyIgnoresFragmentsOnly() {
        // D14: a fragment change is the same document. For a YouTube
        // watch page the document is the video itself: consent and
        // tracking redirects re-issue the same video under different
        // queries, and treating each hop as a new document wipes the
        // extracted entry before the sheet sees it. A different video
        // id is still a different document, and non-YouTube pages keep
        // the previous rule (a query change is a different document).
        assertEquals(
            "youtube:AAAAAAAAAAA",
            pageDocumentKey("https://www.youtube.com/watch?v=AAAAAAAAAAA#t=10"),
        )
        assertEquals(
            "youtube:AAAAAAAAAAA",
            pageDocumentKey("https://www.youtube.com/watch?v=AAAAAAAAAAA"),
        )
        assertEquals(
            "youtube:AAAAAAAAAAA",
            pageDocumentKey("https://m.youtube.com/watch?v=AAAAAAAAAAA&si=abc&pp=xyz"),
        )
        assertEquals(
            "youtube:BBBBBBBBBBB",
            pageDocumentKey("https://www.youtube.com/watch?v=BBBBBBBBBBB"),
        )
        assertEquals(
            "https://example.com/page?x=1",
            pageDocumentKey("https://example.com/page?x=1"),
        )
        assertEquals(
            "https://example.com/page?x=2",
            pageDocumentKey("https://example.com/page?x=2"),
        )
        assertEquals(
            "https://example.com/page?x=1",
            pageDocumentKey("https://example.com/page?x=1#frag"),
        )
    }

    @Test
    fun shouldClassifyMediaRequestOnlyForGetOnAllowedHosts() {
        // D37: blocked hosts and non-GET requests are never classified as media.
        assertTrue(shouldClassifyMediaRequest("GET", blocked = false))
        assertTrue(shouldClassifyMediaRequest("get", blocked = false))
        assertFalse(shouldClassifyMediaRequest("GET", blocked = true))
        assertFalse(shouldClassifyMediaRequest("POST", blocked = false))
        assertFalse(shouldClassifyMediaRequest(null, blocked = false))
    }
}
