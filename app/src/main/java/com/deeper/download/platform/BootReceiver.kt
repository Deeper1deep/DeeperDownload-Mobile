package com.deeper.download.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.deeper.download.core.RecoveryPolicy
import com.deeper.download.core.torrentRecoveryNeed
import com.deeper.download.deeperApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * After the phone restarts, or after the app itself is updated, brings the saved downloads and
 * torrents back. Building the app restores both lists (what the user paused stays paused); this
 * receiver then starts the services so the restored work is not killed right away.
 *
 * Android 15 and later do not allow a data-sync service to start from the boot broadcast. There the
 * user gets a notification to tap, and the scheduled recovery work (see [DownloadRecovery]) runs
 * when the system allows it.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val boot = intent.action == Intent.ACTION_BOOT_COMPLETED
        if (!boot && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.deeperApp
        // Alarms do not survive a reboot or an update: re-running the start decision re-arms a scheduled wait.
        app.engine.recheckSchedule()
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(LOAD_WAIT_MS) { app.torrentEngine.awaitLoaded() }
                val downloads = RecoveryPolicy.need(app.engine.items.value, app.engine.clockWaiting.value) != RecoveryPolicy.Need.NONE
                val torrents = torrentRecoveryNeed(app.torrentEngine.items.value) != RecoveryPolicy.Need.NONE
                if (!downloads && !torrents) return@launch
                if (boot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    app.notifier.resumeAfterRestart()
                } else {
                    if (downloads) DownloadService.start(context)
                    if (torrents) TorrentService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val LOAD_WAIT_MS = 8_000L
    }
}
