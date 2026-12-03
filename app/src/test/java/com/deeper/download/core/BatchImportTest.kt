package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchImportTest {
    @Test
    fun oneLinkPerLine() {
        val text = "https://example.com/a.mp4\nhttps://example.com/b.mp4\nhttps://files.org/c.zip"
        assertEquals(
            listOf("https://example.com/a.mp4", "https://example.com/b.mp4", "https://files.org/c.zip"),
            parseBatchInput(text),
        )
    }

    @Test
    fun mixedTextKeepsOnlyTheLinksInOrder() {
        val text = "hey, get this one https://example.com/a.mp4. and also " +
            "(https://example.com/b.mp4), the rest is just talk"
        assertEquals(
            listOf("https://example.com/a.mp4", "https://example.com/b.mp4"),
            parseBatchInput(text),
        )
    }

    @Test
    fun duplicatesInTheTextAppearOnce() {
        val text = "https://example.com/a.mp4\nhttps://example.com/a.mp4\nhttps://example.com/b.mp4"
        assertEquals(
            listOf("https://example.com/a.mp4", "https://example.com/b.mp4"),
            parseBatchInput(text),
        )
    }

    @Test
    fun nonHttpAndInvalidLinksAreIgnored() {
        val text = "ftp://example.com/x.zip\nhttps://nodot\nhttps://example.com/real.mp4"
        assertEquals(listOf("https://example.com/real.mp4"), parseBatchInput(text))
    }

    @Test
    fun emptyOrLinklessTextGivesAnEmptyList() {
        assertTrue(parseBatchInput("").isEmpty())
        assertTrue(parseBatchInput("no links here at all").isEmpty())
    }

    @Test
    fun dedupeDropsLinksAlreadyPresent() {
        val existing = setOf("https://example.com/a.mp4", "https://example.com/c.mp4")
        val incoming = listOf(
            "https://example.com/a.mp4",
            "https://example.com/b.mp4",
            "https://example.com/c.mp4",
            "https://example.com/d.mp4",
        )
        assertEquals(
            listOf("https://example.com/b.mp4", "https://example.com/d.mp4"),
            dedupeAgainst(existing, incoming),
        )
    }

    @Test
    fun magnetLinksAreParsedInOrder() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(
            listOf(magnet, "https://example.com/a.mp4"),
            parseBatchInput("$magnet\nhttps://example.com/a.mp4"),
        )
        assertEquals(
            listOf("https://example.com/a.mp4", magnet),
            parseBatchInput("https://example.com/a.mp4 then $magnet"),
        )
    }

    @Test
    fun dedupeEdgeCases() {
        val incoming = listOf("https://example.com/a.mp4", "https://example.com/b.mp4")
        assertEquals(incoming, dedupeAgainst(emptySet(), incoming))
        assertTrue(dedupeAgainst(incoming.toSet(), incoming).isEmpty())
        assertTrue(dedupeAgainst(setOf("https://example.com/a.mp4"), emptyList()).isEmpty())
    }
}
