package com.deeper.download.platform

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deeper.download.core.RecoveryPolicy
import com.deeper.download.core.torrentRecoveryNeed
import com.deeper.download.deeperApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * A safety net for unfinished downloads. While downloads are waiting to run, one unique piece of
 * WorkManager work is kept scheduled. If Android kills the process and does not restart the
 * download service, the work starts the app again once a suitable network exists; building the app
 * restores the saved downloads, and the work then starts the service (or, where Android does not
 * allow that, keeps the process busy for a few minutes while the queue runs).
 *
 * This is best effort. Android decides when background work runs, and nothing runs after the user
 * force-stops the app. At most one such work item exists, and the engine never starts a download
 * that is already running, so it cannot create duplicate jobs.
 */
object DownloadRecovery {
    private const val WORK_NAME = "download-recovery"

    private const val KEY_NEED = "need"

    /** The first check comes this long after unfinished work appears: normally the service is already running. */
    private const val FIRST_CHECK_MINUTES = 5L

    /** Brings the scheduled work in line with [need]: scheduled while work is unfinished, cancelled otherwise. */
    fun apply(context: Context, need: RecoveryPolicy.Need) {
        val work = WorkManager.getInstance(context)
        val prefs = context.getSharedPreferences("recovery", Context.MODE_PRIVATE)
        // Replacing cancels a worker that is running right now (it may be the one that woke this
        // process), so existing work is only replaced when the network it waits for changes.
        val sameNetwork = prefs.getString(KEY_NEED, null) == need.name
        prefs.edit().putString(KEY_NEED, need.name).apply()
        if (need == RecoveryPolicy.Need.NONE) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val network = if (need == RecoveryPolicy.Need.UNMETERED_NETWORK) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<RecoveryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setInitialDelay(FIRST_CHECK_MINUTES, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.LINEAR, FIRST_CHECK_MINUTES, TimeUnit.MINUTES)
            .build()
        work.enqueueUniqueWork(WORK_NAME, if (sameNetwork) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, request)
    }
}

/** Runs when the system wakes the app for [DownloadRecovery]. */
class RecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Reading the engines builds them if the process is new, which restores the saved lists.
        val app = applicationContext.deeperApp
        val engine = app.engine
        val torrentEngine = app.torrentEngine
        torrentEngine.awaitLoaded()
        fun downloadsNeed() = RecoveryPolicy.need(engine.items.value, engine.clockWaiting.value)
        fun torrentsNeed() = torrentRecoveryNeed(torrentEngine.items.value)
        fun unfinished() = RecoveryPolicy.combine(downloadsNeed(), torrentsNeed()) != RecoveryPolicy.Need.NONE
        if (!unfinished()) return Result.success()
        var refused = false
        if (downloadsNeed() != RecoveryPolicy.Need.NONE) refused = !DownloadService.start(applicationContext)
        if (torrentsNeed() != RecoveryPolicy.Need.NONE) refused = !TorrentService.start(applicationContext) || refused
        if (refused) {
            // No foreground service allowed from here: stay alive while the queues run, but stay inside the job time limit.
            withTimeoutOrNull(WORK_WINDOW_MS) {
                while (unfinished()) delay(POLL_MS)
            }
        }
        // Still unfinished: ask to be run again later (the system backs off between runs).
        return if (unfinished()) Result.retry() else Result.success()
    }

    private companion object {
        const val WORK_WINDOW_MS = 8L * 60 * 1000
        const val POLL_MS = 2_000L
    }
}
