package com.deeper.download.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.deeper.download.deeperApp
import com.deeper.download.engine.DownloadStatus

/**
 * After the phone restarts, brings the app process up so the saved
 * downloads are restored, and keeps the process alive while restored
 * work runs.
 *
 * The restore itself is the engine's: building the app builds the
 * engine, which loads the saved list (downloads interrupted mid-flight
 * come back queued; downloads the user paused stay paused) and starts
 * pumping the queue. This receiver only has to exist so Android starts
 * the process at boot, and to start the download service when queued
 * work was restored, so the process is not reaped again as soon as
 * onReceive returns.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val engine = context.deeperApp.engine
        // Alarms do not survive a reboot: re-running the start decision re-arms a scheduled wait.
        engine.recheckSchedule()
        val hasQueuedWork = engine.items.value.any {
            it.status == DownloadStatus.QUEUED
        }
        // Work that only waits for its schedule window does not need the service yet.
        if (hasQueuedWork && !engine.clockWaiting.value) DownloadService.start(context)
    }
}
