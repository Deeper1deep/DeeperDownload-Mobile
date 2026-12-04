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
    fun historyIsCapped() {
        var i = item.copy(events = emptyList())
        repeat(100) { i = i.withEvent(DownloadEvent.RETRY, now = it.toLong()) }
        assertEquals(DownloadItem.MAX_EVENTS, i.events.size)
        assertEquals(99L, i.events.last().time)
    }
}
