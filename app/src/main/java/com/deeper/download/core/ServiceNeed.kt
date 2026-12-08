package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentPhase

/** What a foreground service has to do right now. */
enum class ServiceNeed {
    /** Something is transferring or being saved: stay in the foreground and keep the CPU awake. */
    ACTIVE,

    /** Only waiting for a usable network: stay for a short while without a wake lock. */
    WAITING,

    /** Nothing to do. */
    NONE,
}

/** Queued work that only waits for its schedule window is the alarm's job, not the service's. */
fun downloadServiceNeed(items: List<DownloadItem>, clockWaiting: Boolean): ServiceNeed = when {
    items.any { it.isRunning || (it.status == DownloadStatus.QUEUED && !clockWaiting) } -> ServiceNeed.ACTIVE
    // The Wi-Fi-only hold can last for days; the system's background work brings the app back instead.
    items.any { it.status == DownloadStatus.WAITING_NETWORK && it.holdReason == null } -> ServiceNeed.WAITING
    else -> ServiceNeed.NONE
}

/** Paused, finished and failed torrents never keep the service alive. */
fun torrentServiceNeed(items: List<TorrentItem>): ServiceNeed = when {
    items.any { it.record.phase == TorrentPhase.EXPORTING || (it.record.phase.isLive && it.held == NetworkGate.OPEN) } -> ServiceNeed.ACTIVE
    items.any { it.record.phase.isLive } -> ServiceNeed.WAITING
    else -> ServiceNeed.NONE
}

/** What unfinished torrents ask of the system's background work, in [RecoveryPolicy] terms. */
fun torrentRecoveryNeed(items: List<TorrentItem>): RecoveryPolicy.Need {
    val unfinished = items.filter { it.record.phase.isLive || it.record.phase == TorrentPhase.EXPORTING }
    return when {
        unfinished.isEmpty() -> RecoveryPolicy.Need.NONE
        unfinished.all { it.held == NetworkGate.WIFI_ONLY } -> RecoveryPolicy.Need.UNMETERED_NETWORK
        else -> RecoveryPolicy.Need.ANY_NETWORK
    }
}

/** How long a service stays up waiting for the network before it hands over to background work. */
const val SERVICE_NETWORK_WAIT_MS = 10L * 60 * 1000
