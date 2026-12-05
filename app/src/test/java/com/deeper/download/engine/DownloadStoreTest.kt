package com.deeper.download.engine

import com.deeper.download.core.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val item = DownloadItem(
        id = 7,
        url = "https://example.com/a.mp4",
        fileName = "فيديو a.mp4",
        mimeType = "video/mp4",
        category = FileCategory.VIDEO,
        totalBytes = 1000,
        downloadedBytes = 400,
        status = DownloadStatus.PAUSED,
        errorCode = null,
        validator = "\"abc\"",
        resumable = true,
        connections = 16,
        speedLimitBps = 1024,
        createdAt = 123,
        targetRef = "content://media/external/downloads/42",
        events = listOf(DownloadEvent(1, DownloadEvent.ADDED), DownloadEvent(2, DownloadEvent.FAILED, "http:500")),
        speedBps = 999,
        activeConnections = 5,
    )

    @Test
    fun roundTripKeepsEverythingExceptLiveValues() {
        val store = DownloadStore(tmp.root.resolve("d.json"))
        store.save(listOf(item))
        val loaded = store.load().single()
        assertEquals(item.copy(speedBps = 0, activeConnections = 0), loaded)
    }

    @Test
    fun privateFlagSurvivesSavingAndOldFilesDefaultToNotPrivate() {
        val file = tmp.root.resolve("d.json")
        val store = DownloadStore(file)
        store.save(listOf(item.copy(isPrivate = true)))
        assertTrue(store.load().single().isPrivate)
        store.save(listOf(item))
        file.writeText(file.readText().replace(",\"isPrivate\":false", "").replace("\"isPrivate\":false,", ""))
        assertEquals(false, store.load().single().isPrivate)
    }

    @Test
    fun missingOptionalFieldsComeBackAsNull() {
        val store = DownloadStore(tmp.root.resolve("d.json"))
        store.save(listOf(item.copy(mimeType = null, validator = null, resumable = null, events = emptyList())))
        val loaded = store.load().single()
        assertNull(loaded.mimeType)
        assertNull(loaded.validator)
        assertNull(loaded.resumable)
        assertTrue(loaded.events.isEmpty())
    }

    @Test
    fun unreadableFileGivesEmptyListAndIsKept() {
        val file = tmp.root.resolve("d.json")
        file.writeText("{ not json")
        assertTrue(DownloadStore(file).load().isEmpty())
        assertTrue(tmp.root.resolve("d.json.bad").exists())
    }

    @Test
    fun corruptFileFallsBackToThePreviousGoodCopy() {
        val file = tmp.root.resolve("d.json")
        val store = DownloadStore(file)
        store.save(listOf(item))
        val second = item.copy(id = 8, fileName = "second.mp4")
        store.save(listOf(second))
        assertTrue("the first save is kept as the backup", tmp.root.resolve("d.json.bak").exists())
        file.writeText("{ not json")
        val loaded = DownloadStore(file).load()
        assertEquals(listOf(item.copy(speedBps = 0, activeConnections = 0)), loaded)
        assertTrue(tmp.root.resolve("d.json.bad").exists())
    }

    @Test
    fun singleCorruptEntryIsSalvagedFromATruncatedFile() {
        val file = tmp.root.resolve("d.json")
        val good = org.json.JSONObject()
            .put("id", 7)
            .put("url", "https://example.com/a.mp4")
            .put("fileName", "a.mp4")
            .put("category", "VIDEO")
            .put("totalBytes", 1000)
            .put("downloadedBytes", 400)
            .put("status", "PAUSED")
            .put("connections", 16)
            .put("createdAt", 123)
        // The array is truncated mid-object: the first entry must still load.
        file.writeText("[${good},{\"id\":42,\"url\":\"https://example.com/b.mp4\",\"fileName\":\"b")
        val loaded = DownloadStore(file).load()
        assertEquals(1, loaded.size)
        assertEquals(7L, loaded.single().id)
        assertEquals("a.mp4", loaded.single().fileName)
    }

    @Test
    fun editedFileNameSurvivesSaveAndLoad() {
        // A pre-download edit (P3) is stored as the item's fileName, so
        // it must round-trip through the store unchanged, Unicode and
        // duplicate suffix included.
        val edited = item.copy(fileName = "My Edited Name (1).mp4")
        val store = DownloadStore(tmp.root.resolve("d.json"))
        store.save(listOf(edited))
        val loaded = store.load().single()
        assertEquals("My Edited Name (1).mp4", loaded.fileName)
        assertEquals(edited.copy(speedBps = 0, activeConnections = 0), loaded)
    }

    @Test
    fun pairedDownloadFieldsSurviveSaveAndLoad() {
        // A paired YouTube download must keep its audio URL, merge
        // container and quality key across a restart, so a retry can
        // re-download both legs and merge them again.
        val paired = item.copy(
            audioUrl = "https://example.com/a.m4a",
            audioFileName = "audio.m4a",
            mergeContainer = "mp4",
            sourceKey = "1080p|MP4",
            sourcePage = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        )
        val store = DownloadStore(tmp.root.resolve("d.json"))
        store.save(listOf(paired))
        val loaded = store.load().single()
        assertEquals("https://example.com/a.m4a", loaded.audioUrl)
        assertEquals("audio.m4a", loaded.audioFileName)
        assertEquals("mp4", loaded.mergeContainer)
        assertEquals("1080p|MP4", loaded.sourceKey)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", loaded.sourcePage)
        assertEquals(paired.copy(speedBps = 0, activeConnections = 0), loaded)
    }

    @Test
    fun historyIsCapped() {
        var i = item.copy(events = emptyList())
        repeat(100) { i = i.withEvent(DownloadEvent.RETRY, now = it.toLong()) }
        assertEquals(DownloadItem.MAX_EVENTS, i.events.size)
        assertEquals(99L, i.events.last().time)
    }
}
