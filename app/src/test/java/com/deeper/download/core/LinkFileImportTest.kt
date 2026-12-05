package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkFileImportTest {

    @Test
    fun oneLinkPerLine() {
        val text = "https://example.com/a.zip\nhttps://example.com/b.zip\n"
        assertEquals(listOf("https://example.com/a.zip", "https://example.com/b.zip"), parseLinkFile(text))
    }

    @Test
    fun blankLinesAndCommentsAreIgnored() {
        val text = "\n# my links\nhttps://example.com/a.zip\n\n   # indented comment\nhttps://example.com/b.zip\n"
        assertEquals(listOf("https://example.com/a.zip", "https://example.com/b.zip"), parseLinkFile(text))
    }

    @Test
    fun commentContainingALinkStaysIgnored() {
        val text = "# get https://example.com/secret.zip later\nhttps://example.com/a.zip"
        assertEquals(listOf("https://example.com/a.zip"), parseLinkFile(text))
    }

    @Test
    fun crlfFilesParse() {
        val text = "https://example.com/a.zip\r\nhttps://example.com/b.zip\r\n"
        assertEquals(listOf("https://example.com/a.zip", "https://example.com/b.zip"), parseLinkFile(text))
    }

    @Test
    fun badLinesAreSkippedAndTextAroundALinkIsTolerated() {
        val text = "not a link at all\nmirror: https://example.com/a.zip (fast)\nftp://example.com/nope"
        assertEquals(listOf("https://example.com/a.zip"), parseLinkFile(text))
    }

    @Test
    fun duplicatesAreDroppedKeepingFirstOrder() {
        val text = "https://example.com/b.zip\nhttps://example.com/a.zip\nhttps://example.com/b.zip"
        assertEquals(listOf("https://example.com/b.zip", "https://example.com/a.zip"), parseLinkFile(text))
    }

    @Test
    fun magnetLinksAreImported() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(listOf(magnet), parseLinkFile(magnet + "\n"))
    }

    @Test
    fun emptyFileGivesNoLinks() {
        assertEquals(emptyList<String>(), parseLinkFile(""))
        assertEquals(emptyList<String>(), parseLinkFile("\n\n# only comments\n"))
    }
}
