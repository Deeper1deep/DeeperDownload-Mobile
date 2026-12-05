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
import com.deeper.download.deeperApp
import kotlinx.coroutines.flow.first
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

    /** The first check comes this long after unfinished work appears: normally the service is already running. */
    private const val FIRST_CHECK_MINUTES = 5L

    /** Brings the scheduled work in line with [need]: scheduled while work is unfinished, cancelled otherwise. */
    fun apply(context: Context, need: RecoveryPolicy.Need) {
        val work = WorkManager.getInstance(context)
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
        // REPLACE so a change of the network requirement takes effect; callers only call this when the need changes.
        work.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}

/** Runs when the system wakes the app for [DownloadRecovery]. */
class RecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Reading the engine builds the app's engine if the process is new, which restores saved downloads.
        val engine = applicationContext.deeperApp.engine
        fun unfinished() = RecoveryPolicy.need(engine.items.value, engine.clockWaiting.value) != RecoveryPolicy.Need.NONE
        if (!unfinished()) return Result.success()
        val serviceStarted = DownloadService.start(applicationContext)
        if (!serviceStarted) {
            // No foreground service allowed from here: stay alive while the queue runs, but stay inside the job time limit.
            withTimeoutOrNull(WORK_WINDOW_MS) {
                engine.items.first { RecoveryPolicy.need(it, engine.clockWaiting.value) == RecoveryPolicy.Need.NONE }
            }
        }
        // Still unfinished: ask to be run again later (the system backs off between runs).
        return if (unfinished()) Result.retry() else Result.success()
    }

    private companion object {
        const val WORK_WINDOW_MS = 8L * 60 * 1000
    }
}
