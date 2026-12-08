package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.platform.linkStateOf
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentPhase
import com.deeper.download.torrent.TorrentRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAndServiceRulesTest {

    @Test
    fun aLoginPageNetworkIsNotOnline() {
        val portal = linkStateOf(hasInternet = true, validated = false, captivePortal = true, wifi = true, cellular = false, notMetered = true)
        assertFalse(portal.online)
        assertTrue(portal.captivePortal)
        val home = linkStateOf(hasInternet = true, validated = true, captivePortal = false, wifi = true, cellular = false, notMetered = true)
        assertTrue(home.online)
        assertFalse(home.metered)
    }

    @Test
    fun wifiOnlyClosesTheGateOnCellularAndMeteredWifi() {
        assertEquals(NetworkGate.WIFI_ONLY, networkGate(online = true, onWifi = false, metered = true, wifiOnly = true))
        assertEquals(NetworkGate.WIFI_ONLY, networkGate(online = true, onWifi = true, metered = true, wifiOnly = true))
        assertEquals(NetworkGate.OPEN, networkGate(online = true, onWifi = true, metered = false, wifiOnly = true))
        assertEquals(NetworkGate.OPEN, networkGate(online = true, onWifi = false, metered = true, wifiOnly = false))
        assertEquals(NetworkGate.OFFLINE, networkGate(online = false, onWifi = false, metered = true, wifiOnly = false))
    }

    private fun download(status: DownloadStatus, hold: String? = null) =
        DownloadItem(
            id = 1, url = "https://example.com/a", fileName = "a", mimeType = null, category = FileCategory.OTHER,
            totalBytes = 10, downloadedBytes = 0, status = status, connections = 4, createdAt = 1, holdReason = hold,
        )

    @Test
    fun theDownloadServiceStaysForAShortOutageButNotForTheWifiRule() {
        assertEquals(ServiceNeed.ACTIVE, downloadServiceNeed(listOf(download(DownloadStatus.DOWNLOADING)), false))
        assertEquals(ServiceNeed.WAITING, downloadServiceNeed(listOf(download(DownloadStatus.WAITING_NETWORK)), false))
        assertEquals(ServiceNeed.NONE, downloadServiceNeed(listOf(download(DownloadStatus.WAITING_NETWORK, HOLD_REASON_WIFI_ONLY)), false))
        assertEquals(ServiceNeed.NONE, downloadServiceNeed(listOf(download(DownloadStatus.QUEUED)), true))
        assertEquals(ServiceNeed.NONE, downloadServiceNeed(listOf(download(DownloadStatus.PAUSED), download(DownloadStatus.COMPLETED)), false))
    }

    private fun torrent(phase: TorrentPhase, held: NetworkGate = NetworkGate.OPEN) = TorrentItem(
        record = TorrentRecord(
            infoHash = "a".repeat(40),
            name = "t",
            magnet = null,
            hasTorrentFile = true,
            phase = phase,
            files = emptyList(),
            isMultiFile = false,
            totalBytes = 10,
            doneBytes = 0,
            createdAt = 0,
        ),
        live = null,
        speed = 0,
        etaSeconds = null,
        exportedBytes = 0,
        held = held,
    )

    @Test
    fun theTorrentServiceFollowsTheTorrents() {
        assertEquals(ServiceNeed.ACTIVE, torrentServiceNeed(listOf(torrent(TorrentPhase.DOWNLOADING))))
        assertEquals(ServiceNeed.ACTIVE, torrentServiceNeed(listOf(torrent(TorrentPhase.EXPORTING))))
        assertEquals(ServiceNeed.WAITING, torrentServiceNeed(listOf(torrent(TorrentPhase.DOWNLOADING, NetworkGate.WIFI_ONLY))))
        assertEquals(ServiceNeed.NONE, torrentServiceNeed(listOf(torrent(TorrentPhase.PAUSED), torrent(TorrentPhase.COMPLETED))))
        assertEquals(ServiceNeed.NONE, torrentServiceNeed(emptyList()))
    }

    @Test
    fun recoveryWaitsForWifiOnlyWhenEverythingIsHeldByThatRule() {
        val wifi = RecoveryPolicy.Need.UNMETERED_NETWORK
        val any = RecoveryPolicy.Need.ANY_NETWORK
        val none = RecoveryPolicy.Need.NONE
        assertEquals(wifi, torrentRecoveryNeed(listOf(torrent(TorrentPhase.DOWNLOADING, NetworkGate.WIFI_ONLY))))
        assertEquals(any, torrentRecoveryNeed(listOf(torrent(TorrentPhase.DOWNLOADING, NetworkGate.OFFLINE))))
        assertEquals(wifi, RecoveryPolicy.combine(none, wifi))
        assertEquals(any, RecoveryPolicy.combine(wifi, any))
        assertEquals(none, RecoveryPolicy.combine(none, none))
    }

    @Test
    fun boundedReadRefusesOversizedInput() {
        assertArrayEquals(byteArrayOf(1, 2, 3), readAtMost(byteArrayOf(1, 2, 3).inputStream(), 3))
        assertNull(readAtMost(ByteArray(100_000).inputStream(), 99_999))
    }
}
