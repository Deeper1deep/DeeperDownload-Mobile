package com.deeper.download.core

import com.deeper.download.core.RecoveryPolicy.Need
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryPolicyTest {

    private fun item(status: DownloadStatus, hold: String? = null) = DownloadItem(
        id = 1, url = "https://a.com/f", fileName = "f", mimeType = null, category = FileCategory.OTHER,
        totalBytes = 100, downloadedBytes = 10, status = status, connections = 4, createdAt = 0, holdReason = hold,
    )

    @Test
    fun nothingToRecoverWhenEverythingIsPausedFailedOrDone() {
        val items = listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.COMPLETED).map { item(it) }
        assertEquals(Need.NONE, RecoveryPolicy.need(items, waitingForSchedule = false))
        assertEquals(Need.NONE, RecoveryPolicy.need(emptyList(), waitingForSchedule = false))
    }

    @Test
    fun runningQueuedSavingAndWaitingDownloadsNeedRecovery() {
        for (status in listOf(DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK)) {
            assertEquals(status.name, Need.ANY_NETWORK, RecoveryPolicy.need(listOf(item(status)), waitingForSchedule = false))
        }
    }

    @Test
    fun aPausedDownloadNeverKeepsAFinishedOneFromBeingIgnored() {
        val items = listOf(item(DownloadStatus.PAUSED), item(DownloadStatus.DOWNLOADING))
        assertEquals(Need.ANY_NETWORK, RecoveryPolicy.need(items, waitingForSchedule = false))
    }

    @Test
    fun queuedWorkWaitingForItsScheduleIsLeftToTheAlarm() {
        assertEquals(Need.NONE, RecoveryPolicy.need(listOf(item(DownloadStatus.QUEUED)), waitingForSchedule = true))
        assertEquals(Need.ANY_NETWORK, RecoveryPolicy.need(listOf(item(DownloadStatus.DOWNLOADING)), waitingForSchedule = true))
    }

    @Test
    fun workHeldOnlyByTheWifiRuleWaitsForAnUnmeteredNetwork() {
        val held = item(DownloadStatus.WAITING_NETWORK, HOLD_REASON_WIFI_ONLY)
        assertEquals(Need.UNMETERED_NETWORK, RecoveryPolicy.need(listOf(held, held), waitingForSchedule = false))
        assertEquals(Need.ANY_NETWORK, RecoveryPolicy.need(listOf(held, item(DownloadStatus.WAITING_NETWORK)), waitingForSchedule = false))
    }
}
