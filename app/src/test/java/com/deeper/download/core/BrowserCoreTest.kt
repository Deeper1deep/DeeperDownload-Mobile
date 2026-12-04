package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCoreTest {
    @Test fun hostMatchesItselfAndSubdomainsButNotBareTld() {
        val set = setOf("doubleclick.net", "com")
        assertTrue(HostRules.matches("ad.doubleclick.net", set))
        assertTrue(HostRules.matches("DoubleClick.net", set))
        assertTrue(HostRules.matches("www.doubleclick.net", set))
        assertFalse(HostRules.matches("example.com", set))
        assertFalse(HostRules.matches("notdoubleclick.net", set))
    }

    @Test fun sameSiteTreatsSubdomainsAsFirstParty() {
        assertTrue(HostRules.sameSite("cdn.example.com", "www.example.com"))
        assertTrue(HostRules.sameSite("example.com", "m.example.com"))
        assertFalse(HostRules.sameSite("tracker.net", "example.com"))
        assertFalse(HostRules.sameSite("tracker.net", null))
    }

    @Test fun parsesPlainAndHostsFormatLists() {
        val text = """
            # comment
            ! another comment
            0.0.0.0 ads.example.com
            127.0.0.1 localhost
            tracker.example.org   # trailing
            Bad_Host!.com
            1.2.3.4 other.example.net
            plain.example.io
        """.trimIndent()
        assertEquals(setOf("ads.example.com", "tracker.example.org", "plain.example.io"), HostRules.parseList(text))
    }

    @Test fun parseListRespectsLimit() {
        val text = (1..50).joinToString("\n") { "h$it.example.com" }
        assertEquals(10, HostRules.parseList(text, limit = 10).size)
    }

    @Test fun mediaKindFromUrlIgnoresQueryAndFragment() {
        assertEquals(MediaKind.VIDEO, MediaSniffer.kindOfUrl("https://cdn.x.com/a/b/clip.MP4?token=1#t=3"))
        assertEquals(MediaKind.AUDIO, MediaSniffer.kindOfUrl("https://x.com/song.mp3"))
        assertEquals(MediaKind.STREAM, MediaSniffer.kindOfUrl("https://x.com/live/index.m3u8?a=b"))
        assertNull(MediaSniffer.kindOfUrl("https://x.com/page.html"))
        assertNull(MediaSniffer.kindOfUrl("https://x.com/seg/chunk.ts"))
    }

    @Test fun mediaKindFromMime() {
        assertEquals(MediaKind.VIDEO, MediaSniffer.kindOfMime("video/mp4; codecs=avc1"))
        assertEquals(MediaKind.AUDIO, MediaSniffer.kindOfMime("audio/mpeg"))
        assertEquals(MediaKind.STREAM, MediaSniffer.kindOfMime("application/vnd.apple.mpegurl"))
        assertNull(MediaSniffer.kindOfMime("text/html"))
        assertNull(MediaSniffer.kindOfMime(null))
    }

    @Test fun platformHostsAreRecognised() {
        assertTrue(MediaSniffer.isPlatformHost("m.youtube.com"))
        assertTrue(MediaSniffer.isPlatformHost("www.tiktok.com"))
        assertFalse(MediaSniffer.isPlatformHost("example.com"))
        assertFalse(MediaSniffer.isPlatformHost(null))
    }

    @Test fun addressBarInput() {
        assertEquals("https://example.com/a", BrowserInput.resolve(" https://example.com/a "))
        assertEquals("https://example.com", BrowserInput.resolve("example.com"))
        assertEquals("https://example.com/x?y=1", BrowserInput.resolve("example.com/x?y=1"))
        assertEquals(BrowserInput.SEARCH_URL + "hello+world", BrowserInput.resolve("hello world"))
        assertEquals(BrowserInput.SEARCH_URL + "deeper", BrowserInput.resolve("deeper"))
        assertNull(BrowserInput.resolve("   "))
        assertEquals("example.com", BrowserInput.hostOf("https://user@Example.com:8080/p?q"))
        assertNull(BrowserInput.hostOf("about:blank"))
    }
}
