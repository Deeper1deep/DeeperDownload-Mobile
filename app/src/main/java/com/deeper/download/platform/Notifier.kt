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
import com.deeper.download.core.Format
import com.deeper.download.deeperApp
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

    private fun notifyOnFinish(): Boolean = context.deeperApp.settings.settings.value.notifyOnFinish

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
        if (!notifyOnFinish()) return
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

    fun failed(item: DownloadItem) {
        if (!notifyOnFinish()) return
        post(
            item,
            NotificationCompat.Builder(context, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat_download)
                .setContentTitle(context.getString(R.string.notif_failed_title))
                .setContentText(item.fileName)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build(),
        )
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
    }
}
