package com.deeper.download.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentRecordTest {

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val otherHash = "fedcba9876543210fedcba9876543210fedcba98"

    private fun meta(name: String = "Meta Name", total: Long = 1_000) = TorrentMeta(
        infoHash = hash,
        name = name,
        files = listOf(TorrentFile("file.mkv", total)),
        totalSize = total,
        pieceLength = 262_144,
        trackers = listOf("udp://tracker.example:80"),
        webSeeds = emptyList(),
        isPrivate = false,
        isMultiFile = false,
    )

    @Test
    fun phaseFlags() {
        assertTrue(TorrentPhase.FETCHING_METADATA.isLive)
        assertTrue(TorrentPhase.CHECKING.isLive)
        assertTrue(TorrentPhase.DOWNLOADING.isLive)
        assertFalse(TorrentPhase.PAUSED.isLive)
        assertFalse(TorrentPhase.EXPORTING.isLive)
        assertFalse(TorrentPhase.COMPLETED.isLive)
        assertFalse(TorrentPhase.ERROR.isLive)
        TorrentPhase.entries.forEach { assertEquals(it.isLive, it.resumesOnStart) }
        assertTrue(TorrentPhase.COMPLETED.isFinal)
        assertTrue(TorrentPhase.ERROR.isFinal)
        assertFalse(TorrentPhase.DOWNLOADING.isFinal)
        assertFalse(TorrentPhase.PAUSED.isFinal)
    }

    @Test
    fun defaults() {
        val r = TorrentRecord(infoHash = hash, name = "Name")
        assertNull(r.magnet)
        assertFalse(r.hasTorrentFile)
        assertEquals(TorrentPhase.FETCHING_METADATA, r.phase)
        assertTrue(r.files.isEmpty())
        assertFalse(r.isMultiFile)
        assertEquals(0L, r.totalBytes)
        assertEquals(0L, r.doneBytes)
        assertEquals(0L, r.createdAt)
        assertNull(r.completedAt)
        assertNull(r.errorMessage)
        assertNull(r.exportedPath)
        assertFalse(r.hasMetadata)
        assertEquals(0f, r.progress)
    }

    @Test
    fun equalityAndCopy() {
        val a = TorrentRecord(infoHash = hash, name = "Name", totalBytes = 10)
        val b = TorrentRecord(infoHash = hash, name = "Name", totalBytes = 10)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        val c = a.copy(name = "Other")
        assertEquals("Other", c.name)
        assertEquals(a.infoHash, c.infoHash)
        assertFalse(a == c)
        assertFalse(a == TorrentRecord(infoHash = otherHash, name = "Name", totalBytes = 10))
    }

    @Test
    fun progressClamps() {
        assertEquals(0.5f, TorrentRecord(hash, "N", totalBytes = 200, doneBytes = 100).progress)
        assertEquals(1f, TorrentRecord(hash, "N", totalBytes = 200, doneBytes = 250).progress)
        assertEquals(0f, TorrentRecord(hash, "N", totalBytes = 200, doneBytes = -5).progress)
        assertEquals(0f, TorrentRecord(hash, "N", totalBytes = -1, doneBytes = 10).progress)
        assertEquals(0f, TorrentRecord(hash, "N", totalBytes = 0, doneBytes = 0).progress)
    }

    @Test
    fun withProgressClampsAndKeepsTotal() {
        val r = TorrentRecord(hash, "N", totalBytes = 100, doneBytes = 10)
        assertEquals(100L, r.withProgress(150, 100).doneBytes)
        assertEquals(0L, r.withProgress(-3, 100).doneBytes)
        val kept = r.withProgress(40, 0) // unknown total in the reading: keep the stored one
        assertEquals(100L, kept.totalBytes)
        assertEquals(40L, kept.doneBytes)
        val noTotal = TorrentRecord(hash, "N").withProgress(40, 0)
        assertEquals(0L, noTotal.totalBytes)
        assertEquals(0L, noTotal.doneBytes)
    }

    @Test
    fun withMetadataFillsAndClamps() {
        val r = TorrentRecord(hash, "Guess", doneBytes = 5_000)
        val filled = r.withMetadata(meta(total = 1_000))
        assertEquals("Meta Name", filled.name)
        assertEquals(1, filled.files.size)
        assertEquals(1_000L, filled.totalBytes)
        assertEquals(1_000L, filled.doneBytes) // clamped down to the real size
        assertTrue(filled.hasMetadata)
    }

    @Test
    fun phaseChangesAndFailure() {
        val r = TorrentRecord(hash, "N").failed("disk full")
        assertEquals(TorrentPhase.ERROR, r.phase)
        assertEquals("disk full", r.errorMessage)
        // Leaving ERROR clears the message; going to ERROR via withPhase keeps whatever was there.
        assertNull(r.withPhase(TorrentPhase.DOWNLOADING).errorMessage)
        val again = TorrentRecord(hash, "N", errorMessage = "old").withPhase(TorrentPhase.ERROR)
        assertEquals("old", again.errorMessage)
    }

    @Test
    fun fromMagnetUsesDisplayNameAndTrims() {
        val link = MagnetLink.parse("magnet:?xt=urn:btih:$hash&dn=My%20File")!!
        val r = TorrentRecord.fromMagnet(link, "  magnet:?xt=urn:btih:$hash&dn=My%20File  ", now = 42)
        assertEquals(hash, r.infoHash)
        assertEquals("My File", r.name)
        assertEquals("magnet:?xt=urn:btih:$hash&dn=My%20File", r.magnet)
        assertEquals(TorrentPhase.FETCHING_METADATA, r.phase)
        assertEquals(42L, r.createdAt)
        assertFalse(r.hasTorrentFile)
    }

    @Test
    fun fromMagnetWithoutNameFallsBackToHash() {
        val link = MagnetLink.parse("magnet:?xt=urn:btih:$hash")!!
        val r = TorrentRecord.fromMagnet(link, "magnet:?xt=urn:btih:$hash", now = 1)
        assertEquals("torrent-" + hash.take(8), r.name)
    }

    @Test
    fun fromTorrentKnowsEverything() {
        val r = TorrentRecord.fromTorrent(meta(total = 777), now = 9)
        assertEquals(hash, r.infoHash)
        assertEquals("Meta Name", r.name)
        assertTrue(r.hasTorrentFile)
        assertEquals(TorrentPhase.DOWNLOADING, r.phase)
        assertEquals(777L, r.totalBytes)
        assertEquals(9L, r.createdAt)
        assertNull(r.magnet)
    }

    @Test
    fun safeNames() {
        assertEquals("a_b_c", TorrentRecord.safeTorrentName("a/b\\c", hash))
        assertEquals("a_b", TorrentRecord.safeTorrentName("a\u0001b", hash))
        assertEquals("torrent-" + hash.take(8), TorrentRecord.safeTorrentName(null, hash))
        assertEquals("torrent-" + hash.take(8), TorrentRecord.safeTorrentName("", hash))
        assertEquals("torrent-" + hash.take(8), TorrentRecord.safeTorrentName("   ", hash))
        assertEquals("torrent-" + hash.take(8), TorrentRecord.safeTorrentName(".", hash))
        assertEquals("torrent-" + hash.take(8), TorrentRecord.safeTorrentName("..", hash))
        assertEquals("name", TorrentRecord.safeTorrentName("  name  ", hash))
        assertEquals(120, TorrentRecord.safeTorrentName("x".repeat(200), hash).length)
    }
}
