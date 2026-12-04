package com.deeper.download.engine

import com.deeper.download.core.FileCategory

enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, WAITING_NETWORK, SAVING, COMPLETED, FAILED }

/** One line of a download's history. [code] is a stable key the UI turns into a localized sentence. */
data class DownloadEvent(val time: Long, val code: String, val arg: String? = null) {
    companion object {
        const val ADDED = "added"
        const val STARTED = "started"
        const val PAUSED = "paused"
        const val RESUMED = "resumed"
        const val RETRY = "retry"
        const val NETWORK_LOST = "network_lost"
        const val FAILED = "failed"
        const val COMPLETED = "completed"
        const val WIFI_HOLD = "wifi_hold"
        const val SAVE_FOLDER_FALLBACK = "save_folder_fallback"
    }
}

data class DownloadItem(
    val id: Long,
    val url: String,
    val fileName: String,
    val mimeType: String?,
    val category: FileCategory,
    /** -1 when the server does not say. */
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: DownloadStatus,
    /** Machine-readable reason: `http:404`, `network`, `storage`, `incomplete`. */
    val errorCode: String? = null,
    /** ETag or Last-Modified, used to make sure a resumed file is still the same file. */
    val validator: String? = null,
    /** Null until the first request shows whether the server supports resuming. */
    val resumable: Boolean? = null,
    /** Connections requested for this file. */
    val connections: Int,
    /** 0 = no per-file limit. */
    val speedLimitBps: Long = 0,
    val createdAt: Long,
    /** True when [url] is an HLS playlist that is downloaded piece by piece. */
    val isStream: Boolean = false,
    val referer: String? = null,
    /** Started from a private tab: sent without normal-profile cookies. */
    val isPrivate: Boolean = false,
    /** Where the file is being written right now: a pending MediaStore entry or a file. Becomes [savedUri] when done. */
    val targetRef: String? = null,
    val savedUri: String? = null,
    /** Human-readable place the finished file lives, for the details screen. */
    val savedPath: String? = null,
    val events: List<DownloadEvent> = emptyList(),
    // Live values, never saved.
    val speedBps: Long = 0,
    val activeConnections: Int = 0,
    /** Why a setting holds this download back (e.g. `wifi_only` while waiting for Wi-Fi), or null. */
    val holdReason: String? = null,
) {
    val progress: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f

    val isPending: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING || status == DownloadStatus.SAVING

    val isRunning: Boolean
        get() = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.SAVING

    fun withEvent(code: String, arg: String? = null, now: Long = System.currentTimeMillis()): DownloadItem =
        copy(events = (events + DownloadEvent(now, code, arg)).takeLast(MAX_EVENTS))

    companion object {
        const val MAX_EVENTS = 40
    }
}
