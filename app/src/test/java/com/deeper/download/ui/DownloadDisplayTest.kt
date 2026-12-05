package com.deeper.download.ui

import com.deeper.download.engine.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadDisplayTest {

    @Test
    fun statusesFoldIntoFiveChips() {
        assertEquals(StatusChipKind.ACTIVE, statusChipFor(DownloadStatus.DOWNLOADING))
        assertEquals(StatusChipKind.ACTIVE, statusChipFor(DownloadStatus.SAVING))
        assertEquals(StatusChipKind.ACTIVE, statusChipFor(DownloadStatus.WAITING_NETWORK))
        assertEquals(StatusChipKind.QUEUED, statusChipFor(DownloadStatus.QUEUED))
        assertEquals(StatusChipKind.PAUSED, statusChipFor(DownloadStatus.PAUSED))
        assertEquals(StatusChipKind.COMPLETED, statusChipFor(DownloadStatus.COMPLETED))
        assertEquals(StatusChipKind.FAILED, statusChipFor(DownloadStatus.FAILED))
    }

    @Test
    fun progressMetaCombinesSpeedAndEta() {
        // 500 KB done of 1.5 MB at 250 KB/s -> about 4 seconds left.
        val text = progressMetaText(downloadedBytes = 512_000, totalBytes = 1_536_000, speedBps = 256_000)
        assertEquals("250 KB/s · 0:04", text)
    }

    @Test
    fun progressMetaDropsWhatItCannotKnow() {
        assertEquals("", progressMetaText(0, 1_000, 0))                    // no speed yet
        assertEquals("250 KB/s", progressMetaText(512_000, -1, 256_000))   // unknown total: no ETA
        assertEquals("250 KB/s", progressMetaText(1_536_000, 1_536_000, 256_000)) // done: no ETA
    }
}
