package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserControllerLogicTest {
    @Test
    fun pageDocumentKeyIgnoresFragmentsOnly() {
        // D14: a fragment change is the same document; a query change is a different one.
        assertEquals(
            "https://www.youtube.com/watch?v=A",
            pageDocumentKey("https://www.youtube.com/watch?v=A#t=10"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=A",
            pageDocumentKey("https://www.youtube.com/watch?v=A"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=B",
            pageDocumentKey("https://www.youtube.com/watch?v=B"),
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
