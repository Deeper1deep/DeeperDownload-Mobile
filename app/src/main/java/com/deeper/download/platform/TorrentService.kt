package com.deeper.download.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.deeper.download.core.SERVICE_NETWORK_WAIT_MS
import com.deeper.download.core.ServiceNeed
import com.deeper.download.core.torrentServiceNeed
import com.deeper.download.deeperApp
import com.deeper.download.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while torrents download, seed or are being saved, and shows the ongoing
 * notification. The [TorrentEngine] (owned by the application) does the work; this service only
 * follows its list and stops itself when no torrent needs it.
 */
class TorrentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var giveUp: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val engine: TorrentEngine get() = deeperApp.torrentEngine

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!promoteToForeground()) {
            // Android does not allow it right now; the torrents run while the app is alive.
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PAUSE_ALL) engine.pauseAll()
        if (watcher == null) {
            watcher = scope.launch {
                // After a process restart the list is still loading; an empty one must not stop us.
                engine.awaitLoaded()
                var lastShown = 0L
                engine.items.collect { items ->
                    when (torrentServiceNeed(items)) {
                        ServiceNeed.ACTIVE -> {
                            giveUp?.cancel()
                            giveUp = null
                            holdWakeLock()
                        }
                        ServiceNeed.WAITING -> {
                            releaseWakeLock()
                            if (giveUp == null) {
                                giveUp = scope.launch {
                                    delay(SERVICE_NETWORK_WAIT_MS)
                                    stopSelf()
                                }
                            }
                        }
                        ServiceNeed.NONE -> {
                            stopSelf()
                            return@collect
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastShown >= 1000) {
                        lastShown = now
                        runCatching {
                            @Suppress("MissingPermission")
                            NotificationManagerCompat.from(this@TorrentService).notify(Notifier.ID_TORRENT, deeperApp.notifier.torrents(items))
                        }
                    }
                }
            }
        }
        // Sticky: after a process kill Android may restart the service, and the engine restores the torrents.
        return START_STICKY
    }

    /** Android 15 limits data-sync services; pause cleanly instead of being killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        engine.pauseAll()
        stopSelf()
    }

    private fun promoteToForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this,
            Notifier.ID_TORRENT,
            deeperApp.notifier.torrents(engine.items.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        true
    } catch (e: Exception) {
        false
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deeper:torrent").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
    }

    override fun onDestroy() {
        scope.cancel()
        watcher = null
        giveUp = null
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.deeper.download.action.PAUSE_TORRENTS"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60 * 60 * 1000

        /** Starts the service. Returns false when Android refuses a background start. */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, TorrentService::class.java))
            true
        } catch (e: Exception) {
            false
        }
    }
}
