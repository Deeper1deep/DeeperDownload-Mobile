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

    @Test
    fun extractAllFromEmptyOrLinklessText() {
        assertEquals(emptyList<String>(), extractAllUrls(""))
        assertEquals(emptyList<String>(), extractAllUrls("   \n  "))
        assertEquals(emptyList<String>(), extractAllUrls("no links in this text"))
    }

    @Test
    fun extractAllFindsOneLink() {
        assertEquals(
            listOf("https://example.com/a.mp4"),
            extractAllUrls("download https://example.com/a.mp4 now"),
        )
    }

    @Test
    fun extractAllFindsManyLinksInOrder() {
        val text = "https://example.com/1.mp4\n" +
            "second one: https://example.com/2.mp4, and third https://example.com/3.mp3 " +
            "plus http://files.example.org/4.zip"
        assertEquals(
            listOf(
                "https://example.com/1.mp4",
                "https://example.com/2.mp4",
                "https://example.com/3.mp3",
                "http://files.example.org/4.zip",
            ),
            extractAllUrls(text),
        )
    }

    @Test
    fun extractAllRemovesDuplicatesKeepingFirstOrder() {
        val text = "https://example.com/a.mp4 https://example.com/b.mp4 " +
            "https://example.com/a.mp4. again https://example.com/b.mp4"
        assertEquals(
            listOf("https://example.com/a.mp4", "https://example.com/b.mp4"),
            extractAllUrls(text),
        )
    }

    @Test
    fun extractAllHandlesParenthesesAndQuotes() {
        assertEquals(
            listOf("https://example.com/a.mp4"),
            extractAllUrls("(watch this: https://example.com/a.mp4)"),
        )
        assertEquals(
            listOf("https://en.wikipedia.org/wiki/Foo_(bar)"),
            extractAllUrls("(see https://en.wikipedia.org/wiki/Foo_(bar))"),
        )
        assertEquals(
            listOf("https://example.com/quoted.mp4"),
            extractAllUrls("she wrote \"https://example.com/quoted.mp4\"."),
        )
    }

    @Test
    fun extractAllIgnoresNonHttpSchemes() {
        val text = "ftp://example.com/file.zip magnet:?xt=urn:btih:abc " +
            "file:///sdcard/x.mp4 but https://example.com/real.mp4 works"
        assertEquals(listOf("https://example.com/real.mp4"), extractAllUrls(text))
    }

    @Test
    fun extractAllHandlesVeryLongText() {
        val filler = "just some words without any links ".repeat(5_000)
        val text = filler + "https://example.com/first.mp4 " + filler +
            "\nhttps://example.com/second.mp4\n" + filler + " https://example.com/first.mp4"
        assertEquals(
            listOf("https://example.com/first.mp4", "https://example.com/second.mp4"),
            extractAllUrls(text),
        )
    }

    @Test
    fun sharedLinkFindsMagnetLinks() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=ubuntu"
        assertEquals(magnet, extractSharedLink("take this: $magnet please"))
    }

    @Test
    fun sharedLinkPicksWhicheverComesFirst() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(magnet, extractSharedLink("$magnet or https://example.com/file.zip"))
        assertEquals(
            "https://example.com/file.zip",
            extractSharedLink("https://example.com/file.zip or $magnet"),
        )
    }

    @Test
    fun sharedLinkBehavesLikeFirstUrlForPlainLinks() {
        assertEquals("https://example.com/a.mp4", extractSharedLink("watch https://example.com/a.mp4."))
        assertNull(extractSharedLink("no links here"))
    }
}
