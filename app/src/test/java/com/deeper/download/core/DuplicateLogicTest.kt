package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateLogicTest {
    @Test
    fun lowercasesSchemeAndHostOnly() {
        assertEquals("http://example.com/Path", normalizeUrlForCompare("HTTP://Example.COM/Path"))
        assertEquals("https://example.com/x?A=Bc", normalizeUrlForCompare("HTTPS://EXAMPLE.COM/x?A=Bc"))
    }

    @Test
    fun dropsTheFragment() {
        assertEquals("https://a.com/x", normalizeUrlForCompare("https://a.com/x#section"))
        assertEquals("https://a.com/x?y=1", normalizeUrlForCompare("https://a.com/x?y=1#frag"))
    }

    @Test
    fun dropsTrailingSlashes() {
        assertEquals("https://a.com/x", normalizeUrlForCompare("https://a.com/x/"))
        assertEquals("https://a.com", normalizeUrlForCompare("https://a.com/"))
        assertEquals("https://a.com", normalizeUrlForCompare("https://a.com"))
        // A slash inside the path is untouched.
        assertEquals("https://a.com/x/y", normalizeUrlForCompare("https://a.com/x/y"))
    }

    @Test
    fun dropsDefaultPortsKeepsOthers() {
        assertEquals("http://a.com/x", normalizeUrlForCompare("http://a.com:80/x"))
        assertEquals("https://a.com/x", normalizeUrlForCompare("https://a.com:443/x"))
        assertEquals("https://a.com:8443/x", normalizeUrlForCompare("https://a.com:8443/x"))
        // 443 is not the default for http, so it stays.
        assertEquals("http://a.com:443/x", normalizeUrlForCompare("http://a.com:443/x"))
    }

    @Test
    fun keepsTheQueryExactly() {
        assertEquals(
            "https://a.com/f.mp4?token=AbC&dl=1",
            normalizeUrlForCompare("https://A.com/f.mp4?token=AbC&dl=1"),
        )
    }

    @Test
    fun duplicatesAcrossSpellings() {
        val existing = listOf("https://example.com/file.mp4")
        assertTrue(isDuplicateDownload("HTTPS://EXAMPLE.COM/file.mp4", existing))
        assertTrue(isDuplicateDownload("https://example.com/file.mp4#part", existing))
        assertTrue(isDuplicateDownload("https://example.com:443/file.mp4", existing))
        assertTrue(isDuplicateDownload("  https://example.com/file.mp4  ", existing))
    }

    @Test
    fun rootSlashSpellingsAreDuplicates() {
        assertTrue(isDuplicateDownload("https://a.com/", listOf("https://a.com")))
        assertTrue(isDuplicateDownload("https://a.com", listOf("https://a.com/")))
    }

    @Test
    fun differentUrlsAreNotDuplicates() {
        val existing = listOf("https://example.com/file.mp4?token=1")
        assertFalse(isDuplicateDownload("https://example.com/file.mp4?token=2", existing))
        assertFalse(isDuplicateDownload("https://example.com/other.mp4?token=1", existing))
        assertFalse(isDuplicateDownload("https://other.com/file.mp4?token=1", existing))
        assertFalse(isDuplicateDownload("http://example.com/file.mp4?token=1", existing))
        assertFalse(isDuplicateDownload("https://example.com/File.mp4?token=1", existing))
    }

    @Test
    fun emptyExistingIsNeverADuplicate() {
        assertFalse(isDuplicateDownload("https://a.com/x", emptyList()))
    }
}
