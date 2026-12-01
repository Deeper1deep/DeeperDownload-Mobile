package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    @Test
    fun acceptsHttpAndHttps() {
        assertTrue(isValidLink("https://example.com/video.mp4"))
        assertTrue(isValidLink("http://example.com"))
        assertTrue(isValidLink("  https://youtu.be/abc123  "))
    }

    @Test
    fun rejectsInvalidLinks() {
        assertFalse(isValidLink(""))
        assertFalse(isValidLink("example.com"))
        assertFalse(isValidLink("ftp://example.com/file"))
        assertFalse(isValidLink("https://"))
        assertFalse(isValidLink("https://nodot"))
        assertFalse(isValidLink("https://exa mple.com"))
    }

    @Test
    fun extractsLinkFromSharedText() {
        assertEquals(
            "https://example.com/a.mp4",
            extractFirstUrl("شوف ده https://example.com/a.mp4. حلو جدًا"),
        )
        assertEquals("https://example.com/x", extractFirstUrl("see https://example.com/x, then"))
        assertNull(extractFirstUrl("no link here"))
    }

    @Test
    fun keepsBalancedParenthesesInLinks() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Foo_(bar)",
            extractFirstUrl("(see https://en.wikipedia.org/wiki/Foo_(bar))"),
        )
    }
}
