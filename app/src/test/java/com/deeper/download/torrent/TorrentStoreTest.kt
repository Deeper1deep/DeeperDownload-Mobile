package com.deeper.download.torrent

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Runs against the real store code: the project's unit tests use the real
 * org.json library (not the Android stub), so the JSON path is exercised
 * exactly as on the device.
 */
class TorrentStoreTest {

    private val hashA = "0123456789abcdef0123456789abcdef01234567"
    private val hashB = "fedcba9876543210fedcba9876543210fedcba98"

    private fun tempDir(): File = Files.createTempDirectory("torrent-store-test").toFile()

    private fun record(hash: String, name: String = "Name") = TorrentRecord(
        infoHash = hash,
        name = name,
        magnet = "magnet:?xt=urn:btih:$hash",
        hasTorrentFile = true,
        phase = TorrentPhase.DOWNLOADING,
        files = listOf(TorrentFile("dir/file.mkv", 500), TorrentFile("top.txt", 5)),
        isMultiFile = true,
        totalBytes = 505,
        doneBytes = 250,
        createdAt = 111,
        completedAt = 222,
        exportedPath = "Download/Deeper/Torrents/Name",
    )

    @Test
    fun validHashes() {
        assertTrue(TorrentStore.isValidInfoHash(hashA))
        assertFalse(TorrentStore.isValidInfoHash(hashA.uppercase()))       // uppercase is not the stored form
        assertFalse(TorrentStore.isValidInfoHash(hashA.drop(1)))           // 39 chars
        assertFalse(TorrentStore.isValidInfoHash(hashA + "0"))             // 41 chars
        assertFalse(TorrentStore.isValidInfoHash("g" + hashA.drop(1)))     // non-hex
        assertFalse(TorrentStore.isValidInfoHash(""))
    }

    @Test
    fun cleanupIsRefusedOnceTheListWasDamaged() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        assertFalse("no list yet: nothing may be treated as an orphan", store.isCleanupSafe())
        store.save(listOf(record(hashA)))
        store.load()
        assertTrue(store.isCleanupSafe())

        File(dir, "torrents.json").writeText("[{broken")
        store.load()
        store.save(listOf(record(hashB)))
        // Still unsafe after a fresh list was written: the damaged one may have named other torrents.
        assertFalse(store.isCleanupSafe())
    }

    @Test
    fun oneUnreadableEntryAlsoBlocksCleanup() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        File(dir, "torrents.json").writeText("[{\"infoHash\":\"nonsense\"}]")
        assertTrue(store.load().isEmpty())
        store.save(emptyList())
        assertFalse(store.isCleanupSafe())
    }

    @Test
    fun missingFileLoadsEmpty() {
        assertTrue(TorrentStore(tempDir()).load().isEmpty())
    }

    @Test
    fun roundTripKeepsEverything() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        val records = listOf(record(hashA, "Alpha"), record(hashB, "Beta").copy(phase = TorrentPhase.ERROR, errorMessage = "boom"))
        store.save(records)
        assertEquals(records, store.load())
        assertTrue(File(dir, "torrents.json").isFile)
    }

    @Test
    fun duplicateHashesLoadOnce() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        store.save(listOf(record(hashA, "First"), record(hashA, "Second")))
        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals("First", loaded[0].name)
    }

    @Test
    fun corruptFileIsKeptAsideAndLoadsEmpty() {
        val dir = tempDir()
        File(dir, "torrents.json").writeText("this is not json {{{")
        val store = TorrentStore(dir)
        assertTrue(store.load().isEmpty())
        assertTrue(File(dir, "torrents.json.bad").isFile)
    }

    @Test
    fun badEntriesAreSkippedNotFatal() {
        val dir = tempDir()
        // One entry with a bad hash, one good entry, written by hand.
        File(dir, "torrents.json").writeText(
            """[{"infoHash":"not-a-hash","name":"Bad","phase":"DOWNLOADING"},""" +
                """{"infoHash":"$hashA","name":"Good","phase":"PAUSED","totalBytes":10}]""",
        )
        val loaded = TorrentStore(dir).load()
        assertEquals(1, loaded.size)
        assertEquals("Good", loaded[0].name)
        assertEquals(TorrentPhase.PAUSED, loaded[0].phase)
    }

    @Test
    fun unknownPhaseLoadsAsPaused() {
        val dir = tempDir()
        File(dir, "torrents.json").writeText(
            """[{"infoHash":"$hashA","name":"Future","phase":"FROM_A_NEWER_VERSION"}]""",
        )
        assertEquals(TorrentPhase.PAUSED, TorrentStore(dir).load()[0].phase)
    }

    @Test
    fun torrentAndResumeBytesRoundTrip() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        assertNull(store.readTorrentFile(hashA))
        assertNull(store.readResumeData(hashA))
        store.saveTorrentFile(hashA, byteArrayOf(1, 2, 3))
        store.saveResumeData(hashA, byteArrayOf(9, 8))
        assertArrayEquals(byteArrayOf(1, 2, 3), store.readTorrentFile(hashA))
        assertArrayEquals(byteArrayOf(9, 8), store.readResumeData(hashA))
        assertTrue(File(dir, "$hashA.torrent").isFile)
        assertTrue(File(dir, "$hashA.resume").isFile)
    }

    @Test
    fun badHashIsRefusedForFiles() {
        val store = TorrentStore(tempDir())
        assertThrows(IllegalArgumentException::class.java) { store.saveTorrentFile("../escape", byteArrayOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { store.readResumeData("nope") }
        assertThrows(IllegalArgumentException::class.java) { store.deleteFiles("") }
    }

    @Test
    fun deleteFilesRemovesBoth() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        store.saveTorrentFile(hashA, byteArrayOf(1))
        store.saveResumeData(hashA, byteArrayOf(2))
        store.deleteFiles(hashA)
        assertNull(store.readTorrentFile(hashA))
        assertNull(store.readResumeData(hashA))
    }

    @Test
    fun orphansAreRemovedAndCounted() {
        val dir = tempDir()
        val store = TorrentStore(dir)
        store.saveTorrentFile(hashA, byteArrayOf(1))
        store.saveResumeData(hashA, byteArrayOf(2))
        store.saveTorrentFile(hashB, byteArrayOf(3))
        store.saveResumeData(hashB, byteArrayOf(4))
        File(dir, "unrelated.txt").writeText("keep me")
        val removed = store.removeOrphans(listOf(hashA))
        assertEquals(2, removed)
        assertTrue(File(dir, "$hashA.torrent").isFile)
        assertFalse(File(dir, "$hashB.torrent").exists())
        assertFalse(File(dir, "$hashB.resume").exists())
        assertTrue(File(dir, "unrelated.txt").isFile)
    }
}
