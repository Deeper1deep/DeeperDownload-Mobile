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
import com.deeper.download.DeeperApp
import com.deeper.download.core.SERVICE_NETWORK_WAIT_MS
import com.deeper.download.core.ServiceNeed
import com.deeper.download.core.downloadServiceNeed
import com.deeper.download.engine.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while downloads are running. The engine does the work;
 * this service only owns the ongoing notification and a wake lock, and stops itself when nothing is left to do.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var giveUp: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var bubble: FloatingBubble? = null
    private var bubbleWatcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as DeeperApp).engine
        if (!promoteToForeground()) {
            // Android refuses a foreground service right now (for example a background start on
            // Android 12+). Downloads keep running while the app is alive; recovery is left to the
            // system's restart and to DownloadRecovery.
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PAUSE_ALL) engine.pauseAll()
        // D32: the failed notification's Retry action re-queues one item.
        if (intent?.action == ACTION_RETRY_ONE) {
            val id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L)
            if (id >= 0) engine.retry(listOf(id))
        }
        if (bubbleWatcher == null) {
            val app = application as DeeperApp
            val floating = FloatingBubble(this).also { bubble = it }
            bubbleWatcher = scope.launch {
                combine(engine.items, app.settings.settings, app.inForeground) { items, settings, foreground ->
                    if (!settings.floatingBubble || foreground) {
                        null
                    } else {
                        com.deeper.download.core.bubbleState(
                            items.map {
                                com.deeper.download.core.BubbleItem(
                                    active = it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.SAVING || it.status == DownloadStatus.QUEUED,
                                    totalBytes = it.totalBytes,
                                    downloadedBytes = it.downloadedBytes,
                                )
                            },
                        )
                    }
                }.collect { floating.render(it) }
            }
        }
        if (watcher == null) {
            watcher = scope.launch {
                var lastShown = 0L
                combine(engine.items, engine.clockWaiting) { items, clockWaiting -> items to clockWaiting }.collect { (items, clockWaiting) ->
                    when (downloadServiceNeed(items, clockWaiting)) {
                        ServiceNeed.ACTIVE -> {
                            giveUp?.cancel()
                            giveUp = null
                            holdWakeLock()
                        }
                        // A short outage: stay in the foreground so the downloads can continue by
                        // themselves (Android refuses to restart the service from the background).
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
                            NotificationManagerCompat.from(this@DownloadService).notify(Notifier.ID_PROGRESS, notifier().progress(items))
                        }
                    }
                }
            }
        }
        // Sticky: if Android kills the process while downloads run, it restarts this service with a
        // null intent. The engine restores the saved downloads when the app starts, and the watcher
        // above stops the service again at once if nothing is left to do. Android may still decline
        // to restart it (low memory, force stop, battery limits), so this is not a guarantee.
        return START_STICKY
    }

    /** Android 15 ends data-sync services after about six hours; pause cleanly instead of being killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as DeeperApp).engine.pauseAll()
        stopSelf()
    }

    private fun notifier() = (application as DeeperApp).notifier

    /** True when the service is now in the foreground. */
    private fun promoteToForeground(): Boolean = try {
        val engine = (application as DeeperApp).engine
        val notification = notifier().progress(engine.items.value)
        ServiceCompat.startForeground(this, Notifier.ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        true
    } catch (e: Exception) {
        false
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deeper:download").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    override fun onDestroy() {
        bubble?.hide()
        bubble = null
        scope.cancel()
        watcher = null
        giveUp = null
        bubbleWatcher = null
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.deeper.download.action.PAUSE_ALL"

        /** Re-queues one failed download; the id travels in [EXTRA_DOWNLOAD_ID] (D32). */
        const val ACTION_RETRY_ONE = "com.deeper.download.action.RETRY_ONE"
        const val EXTRA_DOWNLOAD_ID = "com.deeper.download.extra.DOWNLOAD_ID"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60 * 60 * 1000

        /**
         * Starts the service. Returns false when Android refuses a background start; downloads then
         * still run while the app process is alive.
         */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            true
        } catch (e: Exception) {
            false
        }
    }
}
