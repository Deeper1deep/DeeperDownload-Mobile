package com.deeper.download

import com.deeper.download.ui.isValidLink
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkValidationTest {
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
}
