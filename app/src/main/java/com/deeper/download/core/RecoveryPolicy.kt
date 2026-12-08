package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus

/**
 * Whether the system should be asked to bring the app back later to finish downloads, and what
 * network it should wait for first. Android gives no guarantee that background work survives
 * (the process can be killed, or the user can force-stop the app, which cancels everything), so
 * this is a best-effort safety net on top of the foreground service.
 */
object RecoveryPolicy {

    enum class Need {
        /** Nothing is waiting to run. Paused, failed and finished downloads never ask for recovery. */
        NONE,

        /** Unfinished work that can use any connection. */
        ANY_NETWORK,

        /** Unfinished work that is only held back by the Wi-Fi-only rule. */
        UNMETERED_NETWORK,
    }

    /** The need of two engines together: the least demanding network that lets any of them progress. */
    fun combine(a: Need, b: Need): Need = when {
        a == Need.NONE -> b
        b == Need.NONE -> a
        a == Need.ANY_NETWORK || b == Need.ANY_NETWORK -> Need.ANY_NETWORK
        else -> Need.UNMETERED_NETWORK
    }

    /**
     * Work counts as unfinished when it is queued, running, saving or waiting for the network.
     * Queued work that only waits for the schedule window is left to the schedule alarm.
     */
    fun need(items: List<DownloadItem>, waitingForSchedule: Boolean): Need {
        val unfinished = items.filter {
            when (it.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK -> true
                DownloadStatus.QUEUED -> !waitingForSchedule
                else -> false
            }
        }
        if (unfinished.isEmpty()) return Need.NONE
        val allWifiOnly = unfinished.all { it.holdReason == HOLD_REASON_WIFI_ONLY }
        return if (allWifiOnly) Need.UNMETERED_NETWORK else Need.ANY_NETWORK
    }
}
