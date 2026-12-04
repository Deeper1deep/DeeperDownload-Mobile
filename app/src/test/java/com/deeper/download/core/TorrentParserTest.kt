package com.deeper.download.core

import com.deeper.download.torrent.Bencode
import com.deeper.download.torrent.TorrentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class TorrentParserTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    @Test fun parsesMagnetWithNameAndTrackers() {
        val m = TorrentParser.parseMagnet("magnet:?xt=urn:btih:$hash&dn=Ubuntu%2024.04&tr=udp%3A%2F%2Ftracker.example.org%3A80&tr=https%3A%2F%2Ft.example.net%2Fannounce")!!
        assertEquals(hash, m.infoHash)
        assertEquals("Ubuntu 24.04", m.name)
        assertEquals(2, m.trackers.size)
        assertEquals(-1L, m.totalBytes)
    }

    @Test fun magnetWithoutValidHashIsRejected() {
        assertNull(TorrentParser.parseMagnet("magnet:?dn=x"))
        assertNull(TorrentParser.parseMagnet("magnet:?xt=urn:btih:zzzz"))
        assertNull(TorrentParser.parseMagnet("https://example.com"))
        assertFalse(TorrentParser.isMagnet("https://example.com"))
        assertTrue(TorrentParser.isMagnet(" MAGNET:?xt=urn:btih:$hash"))
    }

    @Test fun base32HashIsConvertedToHex() {
        // 20 zero bytes -> 32 'A' in base32
        assertEquals("0".repeat(40), TorrentParser.normalizeHash("A".repeat(32)))
        assertNull(TorrentParser.normalizeHash("1".repeat(32)))
    }

    @Test fun parsesSingleFileTorrentAndComputesInfoHash() {
        val info = mapOf("name" to "movie.mkv", "length" to 1000L, "piece length" to 262144L, "pieces" to ByteArray(40))
        val torrent = Bencode.encode(mapOf("announce" to "http://tracker.example.org/announce", "info" to info))
        val meta = TorrentParser.parseFile(torrent)!!
        assertEquals("movie.mkv", meta.name)
        assertEquals(1000L, meta.totalBytes)
        assertEquals(1, meta.files.size)
        assertEquals(2, meta.pieceCount)
        assertEquals(listOf("http://tracker.example.org/announce"), meta.trackers)
        val expected = MessageDigest.getInstance("SHA-1").digest(Bencode.encode(info)).joinToString("") { "%02x".format(it) }
        assertEquals(expected, meta.infoHash)
    }

    @Test fun parsesMultiFileTorrent() {
        val info = mapOf(
            "name" to "pack",
            "piece length" to 16384L,
            "pieces" to ByteArray(20),
            "files" to listOf(
                mapOf("length" to 10L, "path" to listOf("a", "one.txt")),
                mapOf("length" to 20L, "path" to listOf("two.txt")),
            ),
        )
        val meta = TorrentParser.parseFile(Bencode.encode(mapOf("info" to info)))!!
        assertEquals(30L, meta.totalBytes)
        assertEquals(listOf("a/one.txt", "two.txt"), meta.files.map { it.path })
    }

    @Test fun garbageIsNotATorrent() {
        assertNull(TorrentParser.parseFile(ByteArray(0)))
        assertNull(TorrentParser.parseFile("hello".toByteArray()))
        assertNull(TorrentParser.parseFile(Bencode.encode(mapOf("announce" to "x"))))
        assertNotNull(TorrentParser.parseFile(Bencode.encode(mapOf("info" to mapOf("name" to "n", "length" to 1L)))))
    }
}
