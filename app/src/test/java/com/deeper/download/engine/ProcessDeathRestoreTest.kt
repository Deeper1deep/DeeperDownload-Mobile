package com.deeper.download.engine

import com.deeper.download.core.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Simulates the app process being killed mid-download and the app
 * starting again afterwards.
 *
 * The "kill" is the store instance being dropped with no shutdown
 * hook and no extra save; the "restart" is a brand-new DownloadStore
 * over the same file — exactly the object the engine builds when the
 * app starts. What load() returns then is what the restarted app has
 * to resume from, so progress, status and the saved file location
 * must all survive the boundary unchanged.
 */
class ProcessDeathRestoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun storeFile(): File = tmp.root.resolve("downloads.json")

    /** An item as the last save before the kill would have written it: mid-flight, part-way through. */
    private fun midDownload() = DownloadItem(
        id = 11,
        url = "https://example.com/big.iso",
        fileName = "big.iso",
        mimeType = "application/octet-stream",
        category = FileCategory.OTHER,
        totalBytes = 1_000_000,
        downloadedBytes = 370_000,
        status = DownloadStatus.DOWNLOADING,
        validator = "\"v1\"",
        resumable = true,
        connections = 8,
        createdAt = 42,
        targetRef = "content://media/external/downloads/99",
        savedPath = "/storage/emulated/0/Download/Deeper/big.iso",
        events = listOf(DownloadEvent(1, DownloadEvent.ADDED)),
        speedBps = 55_000,
        activeConnections = 4,
    )

    @Test
    fun midDownloadStateSurvivesAProcessKill() {
        val before = midDownload()
        DownloadStore(storeFile()).save(listOf(before))
        // Process killed here: no further calls on that instance.
        val restored = DownloadStore(storeFile()).load().single()
        assertEquals(370_000L, restored.downloadedBytes)
        assertEquals(1_000_000L, restored.totalBytes)
        assertEquals(DownloadStatus.DOWNLOADING, restored.status)
        assertEquals("/storage/emulated/0/Download/Deeper/big.iso", restored.savedPath)
        assertEquals("content://media/external/downloads/99", restored.targetRef)
        assertEquals(before.copy(speedBps = 0, activeConnections = 0), restored)
    }

    @Test
    fun pausedQueuedAndWaitingItemsKeepTheirStateAcrossARestart() {
        val paused = midDownload().copy(id = 12, status = DownloadStatus.PAUSED, downloadedBytes = 10)
        val queued = midDownload().copy(id = 13, status = DownloadStatus.QUEUED, downloadedBytes = 0)
        val waiting = midDownload().copy(id = 14, status = DownloadStatus.WAITING_NETWORK, downloadedBytes = 500)
        DownloadStore(storeFile()).save(listOf(paused, queued, waiting))
        val restored = DownloadStore(storeFile()).load().associateBy { it.id }
        assertEquals(DownloadStatus.PAUSED, restored.getValue(12).status)
        assertEquals(10L, restored.getValue(12).downloadedBytes)
        assertEquals(DownloadStatus.QUEUED, restored.getValue(13).status)
        assertEquals(0L, restored.getValue(13).downloadedBytes)
        assertEquals(DownloadStatus.WAITING_NETWORK, restored.getValue(14).status)
        assertEquals(500L, restored.getValue(14).downloadedBytes)
    }

    @Test
    fun editedNameSurvivesAProcessKill() {
        // An edited name (P3) is the stored fileName: it must survive
        // the kill/restart boundary exactly like progress and the
        // saved location do.
        val edited = midDownload().copy(fileName = "My Edited Name (1).mp4")
        DownloadStore(storeFile()).save(listOf(edited))
        val restored = DownloadStore(storeFile()).load().single()
        assertEquals("My Edited Name (1).mp4", restored.fileName)
        assertEquals("content://media/external/downloads/99", restored.targetRef)
        assertEquals(edited.copy(speedBps = 0, activeConnections = 0), restored)
    }

    @Test
    fun completedItemKeepsItsSavedLocationAcrossARestart() {
        val done = midDownload().copy(
            id = 15,
            status = DownloadStatus.COMPLETED,
            downloadedBytes = 1_000_000,
            savedUri = "content://media/external/downloads/100",
        )
        DownloadStore(storeFile()).save(listOf(done))
        val restored = DownloadStore(storeFile()).load().single()
        assertEquals(DownloadStatus.COMPLETED, restored.status)
        assertEquals(restored.totalBytes, restored.downloadedBytes)
        assertEquals("content://media/external/downloads/100", restored.savedUri)
        assertEquals("/storage/emulated/0/Download/Deeper/big.iso", restored.savedPath)
        assertTrue(restored.events.isNotEmpty())
    }
}
