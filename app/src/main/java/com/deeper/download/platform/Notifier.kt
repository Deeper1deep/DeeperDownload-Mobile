package com.deeper.download.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.deeper.download.MainActivity
import com.deeper.download.R
import com.deeper.download.core.FailureMessage
import com.deeper.download.core.failureInfoFor
import com.deeper.download.core.Format
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus

class Notifier(private val context: Context) {

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_PROGRESS, context.getString(R.string.notif_channel_progress), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) },
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_DONE, context.getString(R.string.notif_channel_done), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The ongoing notification the download service keeps on screen. */
    fun progress(items: List<DownloadItem>): Notification {
        val running = items.filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.SAVING }
        val title = when {
            running.size == 1 -> context.getString(R.string.notif_downloading_one, running[0].fileName)
            running.size > 1 -> context.getString(R.string.notif_downloading_many, running.size)
            else -> context.getString(R.string.notif_queued_only)
        }
        val done = running.sumOf { it.downloadedBytes }
        val total = running.sumOf { if (it.totalBytes > 0) it.totalBytes else 0L }
        val known = running.isNotEmpty() && running.all { it.totalBytes > 0 }
        val speed = running.sumOf { it.speedBps }
        val b = NotificationCompat.Builder(context, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (running.isNotEmpty()) {
            b.setContentText(if (speed > 0) Format.speed(speed) else "")
            if (known && total > 0) {
                b.setProgress(100, (done * 100 / total).toInt().coerceIn(0, 100), false)
            } else {
                b.setProgress(0, 0, true)
            }
        }
        b.addAction(
            0,
            context.getString(R.string.notif_pause_all),
            PendingIntent.getService(
                context,
                1,
                Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE_ALL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return b.build()
    }

    fun completed(item: DownloadItem) {
        val open = FileActions.openIntent(context, item)
        val tap = if (open != null) {
            PendingIntent.getActivity(context, item.id.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        } else {
            openApp()
        }
        post(
            item,
            NotificationCompat.Builder(context, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(context.getString(R.string.notif_done_title))
                .setContentText(item.fileName)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** A failed download: the file name plus the reason, with a Retry action (D32) — the notification alone used to say only the name. */
    fun failed(item: DownloadItem) {
        val retry = PendingIntent.getService(
            context,
            RETRY_REQUEST_BASE + (item.id % 100_000).toInt(),
            Intent(context, DownloadService::class.java)
                .setAction(DownloadService.ACTION_RETRY_ONE)
                .putExtra(DownloadService.EXTRA_DOWNLOAD_ID, item.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(
            item,
            NotificationCompat.Builder(context, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(context.getString(R.string.notif_failed_title))
                .setContentText(context.getString(R.string.notif_failed_body, item.fileName, failureText(item)))
                .setContentIntent(openApp())
                .addAction(0, context.getString(R.string.action_retry), retry)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** The user-facing reason a download failed, from the same mapping the downloads list uses. */
    private fun failureText(item: DownloadItem): String {
        val info = failureInfoFor(
            item.errorCode,
            thirdPartyCookiesBlocked = item.diagnostics?.thirdPartyCookiesBlocked == true,
        )
        val base = when (info.message) {
            FailureMessage.NO_NETWORK -> context.getString(R.string.error_network)
            FailureMessage.STORAGE_FULL -> context.getString(R.string.error_storage)
            FailureMessage.LINK_EXPIRED -> context.getString(R.string.error_link_expired)
            FailureMessage.WIFI_ONLY_BLOCKED -> context.getString(R.string.error_wifi_only)
            FailureMessage.NOT_FOUND -> context.getString(R.string.error_http_404)
            FailureMessage.RATE_LIMITED -> context.getString(R.string.error_rate_limited)
            FailureMessage.SERVER_ERROR -> context.getString(R.string.error_server_error, info.httpCode)
            FailureMessage.HTTP_ERROR -> context.getString(R.string.error_http, info.httpCode)
            FailureMessage.STREAM_ERROR -> context.getString(R.string.error_stream)
            FailureMessage.SIGN_IN_REQUIRED -> context.getString(R.string.error_sign_in_required)
            FailureMessage.HTTP_REFUSED -> context.getString(R.string.error_http_refused, info.httpCode)
            FailureMessage.TLS_ERROR -> context.getString(R.string.error_tls)
            FailureMessage.DNS_ERROR -> context.getString(R.string.error_dns)
            FailureMessage.TIMEOUT_ERROR -> context.getString(R.string.error_timeout)
            FailureMessage.MERGE_FAILED -> context.getString(R.string.error_merge_failed)
            FailureMessage.QUALITY_GONE -> context.getString(R.string.error_quality_gone)
            FailureMessage.REDIRECT_BLOCKED -> context.getString(R.string.error_redirect_blocked)
            FailureMessage.UNKNOWN -> context.getString(R.string.error_unknown)
        }
        return if (info.thirdPartyCookiesBlocked) {
            "$base — ${context.getString(R.string.error_third_party_cookies_hint)}"
        } else {
            base
        }
    }

    @SuppressLint("MissingPermission")
    private fun post(item: DownloadItem, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_BASE + (item.id % 100_000).toInt(), notification) }
    }

    companion object {
        const val CH_PROGRESS = "progress"
        const val CH_DONE = "done"
        const val ID_PROGRESS = 1
        private const val NOTIFICATION_BASE = 2000
        private const val RETRY_REQUEST_BASE = 300_000
    }
}
