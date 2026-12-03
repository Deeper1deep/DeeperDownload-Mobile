package com.deeper.download.torrent
 
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
 
class TorrentMetaTest {
    // ---- tiny bencode writer, only for building test torrents ----
    private fun bytes(b: ByteArray): ByteArray = ("${b.size}:").toByteArray() + b
    private fun str(v: String): ByteArray = bytes(v.toByteArray(Charsets.UTF_8))
    private fun num(v: Long): ByteArray = "i${v}e".toByteArray()
    private fun list(vararg items: ByteArray): ByteArray =
        "l".toByteArray() + items.fold(ByteArray(0)) { a, b -> a + b } + "e".toByteArray()
    private fun dict(vararg pairs: Pair<String, ByteArray>): ByteArray =
        "d".toByteArray() +
            pairs.sortedBy { it.first }.fold(ByteArray(0)) { a, p -> a + str(p.first) + p.second } +
            "e".toByteArray()
 
    private fun sha1Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }
 
    private val pieces20 = ByteArray(20) { 'A'.code.toByte() }
 
    private fun singleInfo(name: String = "a.txt", length: Long = 5) = dict(
        "length" to num(length),
        "name" to str(name),
        "piece length" to num(16384),
        "pieces" to bytes(pieces20),
    )
 
    private fun assertRefused(data: ByteArray) {
        try {
            TorrentMeta.parse(data)
            fail("expected a TorrentFormatException")
        } catch (expected: TorrentFormatException) {
            // fine
        }
    }
 
    // ---- fixed vectors (info-hashes computed independently with Python's hashlib) ----
    private val fixedSingle =
        "d8:announce39:udp://tracker.example.com:1337/announce4:infod6:lengthi5e4:name5:a.txt12:piece lengthi16384e6:pieces20:AAAAAAAAAAAAAAAAAAAAee"
    private val fixedMulti =
        "d13:announce-listll23:http://t1.example.org/ael23:udp://t2.example.org:8023:http://t1.example.org/aee4:infod5:filesld6:lengthi100e4:pathl3:sub7:one.bineed6:lengthi2000e4:pathl7:two.txteee4:name4:Pack12:piece lengthi32768e6:pieces40:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA7:privatei1eee"
 
    @Test
    fun readsTheFixedSingleFileVector() {
        val t = TorrentMeta.parse(fixedSingle.toByteArray(Charsets.ISO_8859_1))
        assertEquals("57dbb584ee2949d14ea359b3c3e66eba8ff6ac94", t.infoHash)
        assertEquals("a.txt", t.name)
        assertEquals(listOf(TorrentFile("a.txt", 5)), t.files)
        assertEquals(5L, t.totalSize)
        assertEquals(16384L, t.pieceLength)
        assertEquals(listOf("udp://tracker.example.com:1337/announce"), t.trackers)
        assertFalse(t.isMultiFile)
        assertFalse(t.isPrivate)
    }
 
    @Test
    fun readsTheFixedMultiFileVector() {
        val t = TorrentMeta.parse(fixedMulti.toByteArray(Charsets.ISO_8859_1))
        assertEquals("2edb8533674e9af2e70e0f37440a732cb642c360", t.infoHash)
        assertEquals("Pack", t.name)
        assertEquals(listOf(TorrentFile("sub/one.bin", 100), TorrentFile("two.txt", 2000)), t.files)
        assertEquals(2100L, t.totalSize)
        assertEquals(32768L, t.pieceLength)
        assertEquals(listOf("http://t1.example.org/a", "udp://t2.example.org:80"), t.trackers)
        assertTrue(t.isMultiFile)
        assertTrue(t.isPrivate)
    }
 
    // ---- behaviour checks with generated torrents ----
    @Test
    fun infoHashIsTheHashOfTheExactInfoBytes() {
        val info = singleInfo()
        val torrent = dict("comment" to str("hello"), "info" to info, "zzz" to num(1))
        assertEquals(sha1Hex(info), TorrentMeta.parse(torrent).infoHash)
    }
 
    @Test
    fun prefersTheUtf8NameWhenPresent() {
        val info = dict(
            "length" to num(1),
            "name" to str("plain"),
            "name.utf-8" to str("تورنت"),
            "piece length" to num(16384),
            "pieces" to bytes(pieces20),
        )
        assertEquals("تورنت", TorrentMeta.parse(dict("info" to info)).name)
    }
 
    @Test
    fun blankOrDotNamesFallBackToTheHash() {
        val t = TorrentMeta.parse(dict("info" to singleInfo(name = "..")))
        assertEquals("torrent-" + t.infoHash.take(8), t.name)
    }
 
    @Test
    fun folderSeparatorsInANameAreReplaced() {
        assertEquals("a_b", TorrentMeta.parse(dict("info" to singleInfo(name = "a/b"))).name)
    }
 
    @Test
    fun paddingFilesAreHiddenAndNotCounted() {
        val real = dict("length" to num(10), "path" to list(str("real.bin")))
        val pad = dict("attr" to str("p"), "length" to num(999), "path" to list(str(".pad"), str("999")))
        val info = dict(
            "files" to list(real, pad),
            "name" to str("T"),
            "piece length" to num(16384),
            "pieces" to bytes(pieces20),
        )
        val t = TorrentMeta.parse(dict("info" to info))
        assertEquals(listOf(TorrentFile("real.bin", 10)), t.files)
        assertEquals(10L, t.totalSize)
    }
 
    @Test
    fun readsAnnounceListAndWebSeeds() {
        val torrent = dict(
            "announce" to str("udp://a.example.org:80/announce"),
            "announce-list" to list(
                list(str("udp://a.example.org:80/announce"), str("http://b.example.org/announce")),
                list(str("ftp://bad.example.org")),
            ),
            "info" to singleInfo(),
            "url-list" to list(str("http://10.0.2.2:8080/files/"), str("ftp://nope"), str("https://cdn.example.org/x")),
        )
        val t = TorrentMeta.parse(torrent)
        assertEquals(listOf("udp://a.example.org:80/announce", "http://b.example.org/announce"), t.trackers)
        assertEquals(listOf("http://10.0.2.2:8080/files/", "https://cdn.example.org/x"), t.webSeeds)
    }
 
    @Test
    fun aSingleStringWebSeedIsAccepted() {
        val t = TorrentMeta.parse(dict("info" to singleInfo(), "url-list" to str("http://10.0.2.2:8080/a.txt")))
        assertEquals(listOf("http://10.0.2.2:8080/a.txt"), t.webSeeds)
    }
 
    @Test
    fun refusesPathsThatCouldEscapeTheFolder() {
        for (bad in listOf("..", ".", "", "  ")) {
            val file = dict("length" to num(1), "path" to list(str("ok"), str(bad)))
            val info = dict(
                "files" to list(file),
                "name" to str("T"),
                "piece length" to num(16384),
                "pieces" to bytes(pieces20),
            )
            assertRefused(dict("info" to info))
        }
    }
 
    @Test
    fun refusesVersion2OnlyTorrents() {
        val info = dict("file tree" to dict(), "meta version" to num(2), "name" to str("v2"), "piece length" to num(16384))
        assertRefused(dict("info" to info))
    }
 
    @Test
    fun refusesDamagedTorrents() {
        assertRefused(ByteArray(0))
        assertRefused("not a torrent".toByteArray())
        assertRefused("le".toByteArray())
        assertRefused(dict("announce" to str("udp://x.example.org:1")))
        assertRefused(dict("info" to str("nope")))
        // piece list not a multiple of 20
        assertRefused(
            dict(
                "info" to dict(
                    "length" to num(1),
                    "name" to str("x"),
                    "piece length" to num(16384),
                    "pieces" to bytes(ByteArray(19)),
                ),
            ),
        )
        // no length and no files
        assertRefused(
            dict("info" to dict("name" to str("x"), "piece length" to num(16384), "pieces" to bytes(pieces20))),
        )
        // zero piece length
        assertRefused(
            dict(
                "info" to dict(
                    "length" to num(1),
                    "name" to str("x"),
                    "piece length" to num(0),
                    "pieces" to bytes(pieces20),
                ),
            ),
        )
        // negative size
        assertRefused(dict("info" to singleInfo(length = -1)))
    }
 
    @Test
    fun refusesSizesThatOverflow() {
        val files = (1..12).map { dict("length" to num(900_000_000_000_000_000L), "path" to list(str("f$it"))) }
        val info = dict(
            "files" to list(*files.toTypedArray()),
            "name" to str("T"),
            "piece length" to num(16384),
            "pieces" to bytes(pieces20),
        )
        assertRefused(dict("info" to info))
    }
}
 
