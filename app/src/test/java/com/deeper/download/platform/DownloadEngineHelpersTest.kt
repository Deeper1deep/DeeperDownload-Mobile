package com.deeper.download.platform

import com.deeper.download.core.FileCategory
import com.deeper.download.core.PendingSweep
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.hostOfUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/** Pure engine helpers (D23/D24/D26): no Android runtime, no network. */
class DownloadEngineHelpersTest {

    @Test
    fun sameMediaKeyIgnoresTheQueryButNotHostOrPath() {
        assertTrue(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8?token=old",
            "https://cdn.example.com/a/master.m3u8?token=new",
        ))
        assertFalse(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8?token=1",
            "https://cdn.example.com/b/master.m3u8?token=1",
        ))
        assertFalse(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8",
            "https://other.example.com/a/master.m3u8",
        ))
        assertFalse(sameMediaKey("not a url", "https://cdn.example.com/a/master.m3u8"))
        assertFalse(sameMediaKey("https://cdn.example.com/a/master.m3u8", "not a url"))
    }

    /** A stand-in for `android.system.ErrnoException`: the helper reads it by name and errno field, never by import. */
    private class ErrnoException(val errno: Int) : IOException("write failed")

    @Test
    fun fullDiskIsDetectedByErrnoKindBeforeMessageText() {
        assertTrue(isNoSpaceError(IOException("write failed", ErrnoException(28))))
        assertTrue(isNoSpaceError(IOException("write failed", ErrnoException(122))))
        assertFalse(isNoSpaceError(IOException("write failed", ErrnoException(13))))
        assertTrue("the message fallback is kept for filesystems with no errno", isNoSpaceError(IOException("ENOSPC")))
        assertTrue(isNoSpaceError(IOException("No space left on device")))
        assertFalse(isNoSpaceError(IOException("Connection reset")))
    }

    @Test
    fun tlsDnsAndTimeoutAreDistinguishedFromGenericNetworkErrors() {
        assertEquals("tls", tlsDnsTimeoutCode(SSLHandshakeException("bad cert")))
        assertEquals("dns", tlsDnsTimeoutCode(UnknownHostException("cdn.example.com")))
        assertEquals("timeout", tlsDnsTimeoutCode(SocketTimeoutException("read timed out")))
        assertEquals("tls", tlsDnsTimeoutCode(IOException("wrapped", SSLHandshakeException("bad cert"))))
        assertNull(tlsDnsTimeoutCode(IOException("Connection reset")))
    }

    @Test
    fun hostOfUrlKeepsOnlyTheHost() {
        assertEquals(
            "cdn.example.com",
            hostOfUrl("https://cdn.example.com/a/master.m3u8?token=secret-value&sig=abc#frag"),
        )
        assertNull(hostOfUrl("not a url"))
        assertNull(hostOfUrl(null))
    }

    // ---- P3: naming, pause/resume-all, cleanup ----

    @Test
    fun addFileNameSanitizesTheOverrideAndKeepsTheCandidatesExtension() {
        assertEquals("my video.mp4", addFileName("clip.mp4", "my: video.txt", emptySet()))
        assertEquals("clip.mp4", addFileName("clip.mp4", null, emptySet()))
        assertEquals("clip.mp4", addFileName("clip.mp4", "   ", emptySet()))
        assertEquals("clip (1).mp4", addFileName("clip.mp4", "clip", setOf("clip.mp4")))
        assertEquals("CLIP (1).mp4", addFileName("clip.mp4", "CLIP", setOf("clip.mp4")))
        assertEquals("notes.txt", addFileName("notes", "notes.txt", emptySet()))
        assertEquals("download.mp4", addFileName("///.mp4", null, emptySet()))
    }

    @Test
    fun addFileNameAllocatesDistinctNamesForConcurrentSameNameAdds() {
        // Sequential allocation against the growing taken set is what
        // the serialized add() does for concurrent callers (D30).
        val taken = HashSet<String>()
        val first = addFileName("video.mp4", null, taken)
        taken += first
        val second = addFileName("video.mp4", null, taken)
        taken += second
        val third = addFileName("video.mp4", "video", taken)
        assertEquals(listOf("video.mp4", "video (1).mp4", "video (2).mp4"), listOf(first, second, third))
    }

    private fun item(id: Long, status: DownloadStatus) = DownloadItem(
        id = id,
        url = "https://example.com/$id",
        fileName = "$id.mp4",
        mimeType = null,
        category = FileCategory.OTHER,
        totalBytes = -1,
        downloadedBytes = 0,
        status = status,
        connections = 1,
        createdAt = 0,
    )

    @Test
    fun pauseAllCoversSavingAndResumeAllCoversFailed() {
        val items = listOf(
            item(1, DownloadStatus.QUEUED),
            item(2, DownloadStatus.DOWNLOADING),
            item(3, DownloadStatus.SAVING),
            item(4, DownloadStatus.WAITING_NETWORK),
            item(5, DownloadStatus.PAUSED),
            item(6, DownloadStatus.FAILED),
            item(7, DownloadStatus.COMPLETED),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), idsToPauseAll(items))
        assertEquals(listOf(5L, 6L), idsToResumeAll(items))
    }

    @Test
    fun orphanMetaFilesAreOnlyThoseWithNoLiveItem() {
        assertEquals(
            listOf("2.meta", "abc.meta"),
            orphanMetaFiles(listOf("1.meta", "2.meta", "abc.meta", "3.meta.tmp", "notes.txt"), setOf(1L)),
        )
        assertEquals(emptyList<String>(), orphanMetaFiles(listOf("1.meta"), setOf(1L)))
    }

    @Test
    fun pendingEntriesExpireAfterAWeek() {
        assertTrue(
            "killed downloads must not litter the Downloads provider for a year (D32)",
            PendingSweep.PENDING_KEEP_SECONDS <= 7L * 24 * 3600,
        )
    }
}
