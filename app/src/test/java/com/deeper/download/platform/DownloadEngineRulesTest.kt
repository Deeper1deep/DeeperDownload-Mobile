package com.deeper.download.platform

import com.deeper.download.core.FileCategory
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.DownloadStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

class DownloadEngineRulesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun candidate(url: String = "https://example.com/a.mp4", private: Boolean = false) = Candidate(
        url = url,
        fileName = "a.mp4",
        mimeType = "video/mp4",
        sizeBytes = 10,
        announcesRanges = true,
        validator = null,
        isPrivate = private,
    )

    private fun item(status: DownloadStatus, id: Long = 1, url: String = "https://example.com/a.mp4") =
        DownloadItem(
            id = id, url = url, fileName = "a.mp4", mimeType = "video/mp4", category = FileCategory.VIDEO,
            totalBytes = 10, downloadedBytes = 0, status = status, connections = 4, createdAt = id,
        )

    @Test
    fun anUnfinishedDownloadOfTheSameFileIsADuplicate() {
        listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK).forEach {
            assertEquals(it.name, 1L, findActiveDuplicate(listOf(item(it)), candidate())?.id)
        }
    }

    @Test
    fun finishedPausedOrDifferentDownloadsAreNotDuplicates() {
        listOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.PAUSED).forEach {
            assertNull(it.name, findActiveDuplicate(listOf(item(it)), candidate()))
        }
        val running = listOf(item(DownloadStatus.DOWNLOADING))
        assertNull(findActiveDuplicate(running, candidate(url = "https://example.com/b.mp4")))
        // A private download is its own job: it must not share cookies or history with a normal one.
        assertNull(findActiveDuplicate(running, candidate(private = true)))
    }

    @Test
    fun aShortOrOversizedFileIsNotComplete() {
        assertTrue(isCompleteOnDisk(100, 100))
        assertFalse(isCompleteOnDisk(100, 99))
        assertFalse(isCompleteOnDisk(100, 101))
        assertTrue(isCompleteOnDisk(-1, 5))
        assertTrue(isCompleteOnDisk(100, -1))
    }

    @Test
    fun onlyARejectedCertificateIsPermanent() {
        assertTrue(isRejectedCertificate(SSLHandshakeException("bad").apply { initCause(CertificateException("untrusted")) }))
        assertFalse(isRejectedCertificate(SSLException("Connection reset by peer")))
        assertFalse(isRejectedCertificate(SSLHandshakeException("Connection closed during handshake")))
        assertFalse(isRejectedCertificate(SocketTimeoutException()))
        assertFalse(isRejectedCertificate(UnknownHostException("x")))
        assertFalse(isRejectedCertificate(IOException()))
    }

    @Test
    fun onlyWorkFilesOfRemovedDownloadsAreOrphans() {
        val names = listOf("5.meta", "5.vpart", "7.apart", "7.vpart.done", "900.meta", "notes.txt", "noextension")
        assertEquals(listOf("5.meta", "5.vpart"), orphanWorkFiles(names, liveIds = setOf(7L), startedAt = 100))
    }

    @Test
    fun aDamagedListIsReportedSoNothingIsCleanedUp() {
        val file = tmp.newFile("downloads.json")
        val store = DownloadStore(file)
        store.save(listOf(item(DownloadStatus.PAUSED)))
        assertEquals(1, store.load().size)
        assertFalse(store.loadWasDamaged)

        file.writeText("[{\"id\":1")
        file.resolveSibling("downloads.json.bak").delete()
        store.load()
        assertTrue(store.loadWasDamaged)
    }
}
