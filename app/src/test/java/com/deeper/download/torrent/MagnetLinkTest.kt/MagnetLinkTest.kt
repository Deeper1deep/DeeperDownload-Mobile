package com.deeper.download.torrent
 
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
 
class MagnetLinkTest {
    private val hex = "0123456789abcdef0123456789abcdef01234567"
    private val base32 = "AERUKZ4JVPG66AJDIVTYTK6N54ASGRLH"
 
    @Test
    fun parsesHexInfoHash() {
        val m = MagnetLink.parse("magnet:?xt=urn:btih:$hex")
        assertNotNull(m)
        assertEquals(hex, m!!.infoHash)
        assertNull(m.displayName)
        assertTrue(m.trackers.isEmpty())
        assertTrue(m.peers.isEmpty())
    }
 
    @Test
    fun upperCaseHexIsLowercased() {
        assertEquals(hex, MagnetLink.parse("magnet:?xt=urn:btih:${hex.uppercase()}")!!.infoHash)
    }
 
    @Test
    fun base32InfoHashGivesTheSameHex() {
        assertEquals(hex, MagnetLink.parse("magnet:?xt=urn:btih:$base32")!!.infoHash)
        assertEquals(hex, MagnetLink.parse("magnet:?xt=urn:btih:${base32.lowercase()}")!!.infoHash)
    }
 
    @Test
    fun schemeAndKeysAreCaseInsensitive() {
        val m = MagnetLink.parse("MAGNET:?XT=URN:BTIH:$hex&DN=Name")
        assertEquals(hex, m!!.infoHash)
        assertEquals("Name", m.displayName)
    }
 
    @Test
    fun decodesDisplayName() {
        assertEquals("My file name", MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=My%20file+name")!!.displayName)
        assertEquals("تورنت", MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=%D8%AA%D9%88%D8%B1%D9%86%D8%AA")!!.displayName)
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=%20+")!!.displayName)
    }
 
    @Test
    fun keepsBrokenPercentSequencesAsTyped() {
        assertEquals("100%zz", MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=100%25zz")!!.displayName)
        assertEquals("a%", MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=a%")!!.displayName)
    }
 
    @Test
    fun collectsTrackersAndDropsBadOnes() {
        val m = MagnetLink.parse(
            "magnet:?xt=urn:btih:$hex" +
                "&tr=udp%3A%2F%2Ftracker.example.com%3A1337%2Fannounce" +
                "&tr.1=https%3A%2F%2Ft2.example.org%2Fannounce" +
                "&tr=udp%3A%2F%2Ftracker.example.com%3A1337%2Fannounce" +
                "&tr=ftp%3A%2F%2Fbad.example.org" +
                "&tr=notaurl" +
                "&tr=http%3A%2F%2F",
        )!!
        assertEquals(
            listOf("udp://tracker.example.com:1337/announce", "https://t2.example.org/announce"),
            m.trackers,
        )
    }
 
    @Test
    fun collectsValidPeersOnly() {
        val m = MagnetLink.parse(
            "magnet:?xt=urn:btih:$hex" +
                "&x.pe=10.0.2.2:6881" +
                "&x.pe=%5B%3A%3A1%5D%3A6881" +
                "&x.pe=host.example:0" +
                "&x.pe=host.example:70000" +
                "&x.pe=nocolon" +
                "&x.pe=a:b:1" +
                "&x.pe=host.example:+80" +
                "&x.pe=10.0.2.2:6881",
        )!!
        assertEquals(listOf("10.0.2.2:6881", "[::1]:6881"), m.peers)
    }
 
    @Test
    fun firstUsableInfoHashWins() {
        val m = MagnetLink.parse("magnet:?xt=urn:btmh:1220abcdef&xt=urn:btih:$hex&xt=urn:btih:${"f".repeat(40)}")
        assertEquals(hex, m!!.infoHash)
    }
 
    @Test
    fun ignoresFragmentAndSurroundingSpaces() {
        assertEquals(hex, MagnetLink.parse("  magnet:?xt=urn:btih:$hex#frag  ")!!.infoHash)
    }
 
    @Test
    fun rejectsLinksWithoutAUsableInfoHash() {
        assertNull(MagnetLink.parse(""))
        assertNull(MagnetLink.parse("https://example.com/?xt=urn:btih:$hex"))
        assertNull(MagnetLink.parse("magnet:"))
        assertNull(MagnetLink.parse("magnet:?dn=OnlyAName"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btmh:1220abcdef"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:${hex.dropLast(1)}"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:${"g".repeat(40)}"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:${base32.dropLast(1)}1"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:sha1:$hex"))
    }
 
    @Test
    fun rejectsOversizedInput() {
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:$hex&dn=" + "a".repeat(20_000)))
    }
 
    @Test
    fun capsTheNumberOfTrackers() {
        val many = (1..200).joinToString("") { "&tr=udp://t$it.example.org:80" }
        assertEquals(64, MagnetLink.parse("magnet:?xt=urn:btih:$hex$many")!!.trackers.size)
    }
 
    @Test
    fun looksLikeMagnetIsLenient() {
        assertTrue(MagnetLink.looksLikeMagnet("  magnet:?dn=x"))
        assertTrue(MagnetLink.looksLikeMagnet("MAGNET:broken"))
        assertFalse(MagnetLink.looksLikeMagnet("https://example.com/a.torrent"))
        assertFalse(MagnetLink.looksLikeMagnet(""))
    }
}
 
