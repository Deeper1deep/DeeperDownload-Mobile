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
        /** The stream could not be wrapped into an MP4; the original .ts file was kept. */
        const val REMUX_FAILED = "remux_failed"
        /** The engine swapped in a refreshed URL after a 403/410 and retried once (D24). */
        const val REFRESHED = "refreshed"
    }
}

/**
 * Why a download failed, in diagnostic form (D23): which stage of the
 * fetch failed and on which host. Only the host is kept — never the full
 * URL (it may carry signed query params), never a cookie value, never a
 * token. Transient: it lives on the in-memory item only and is never
 * written to [DownloadStore].
 */
data class DownloadDiagnostics(
    /** Which fetch failed: `master`, `variant`, `key`, `init`, `segment`, `probe`, `chunk`, or `file`. */
    val stage: String?,
    /** The host that answered (or failed), without scheme, path, or query. */
    val host: String?,
    val httpCode: Int? = null,
    /** True when the URL was refreshed once after a 403/410 before this failure was recorded. */
    val refreshed: Boolean = false,
    /**
     * True when this 403/401 failure was recorded while third-party-cookie blocking was on (D18):
     * the CDN auth cookie may never have been stored. A fact about the setting at failure time
     * only — never a cookie value, never the URL.
     */
    val thirdPartyCookiesBlocked: Boolean = false,
) {
    /** The redaction-safe one-line form for the diagnostics log: host and stage only. */
    fun describe(): String = listOfNotNull(
        stage?.let { "stage=$it" },
        host?.let { "host=$it" },
        httpCode?.let { "code=$it" },
        if (refreshed) "refreshed" else null,
        if (thirdPartyCookiesBlocked) "third-party-cookies-blocked" else null,
    ).joinToString(" ")
}

/** The host of [url], or null when it is not a parseable URL. Used only to fill [DownloadDiagnostics.host]. */
internal fun hostOfUrl(url: String?): String? =
    runCatching { java.net.URI(url).host }.getOrNull()?.takeIf { it.isNotEmpty() }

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
    /** Sound file joined to [url] (a picture-only file) when the download ends; null for ordinary downloads. */
    val audioUrl: String? = null,
    /** [url] is a video page: the real file is chosen when the download starts (playlist entries). */
    val resolveLater: Boolean = false,
    /** The sound file is turned into an MP3 (ffmpeg) when it has been downloaded. */
    val toMp3: Boolean = false,
    /** Keep only the part from [trimStartMs] to [trimEndMs] (0 = to the end), cut with ffmpeg after the download. */
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val referer: String? = null,
    /** Headers the file's server needs, from the video-page reader; empty for ordinary downloads. */
    val headers: Map<String, String> = emptyMap(),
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
    /** Diagnostic metadata about the last failure (stage + host only). Transient: never saved to disk. */
    val diagnostics: DownloadDiagnostics? = null,
    /**
     * Paired YouTube downloads only: the second (audio) stream's URL,
     * the merged output container (`mp4`/`webm`), the stable quality
     * key and the page the quality came from. Null for ordinary
     * single-file downloads. Persisted like every other stored field,
     * so a paired download survives restarts, retries and queue
     * operations with its pairing intact.
     */
    /** The audio leg's file name when the caller supplied one; the engine derives its temp files from the download id when null. */
    val audioFileName: String? = null,
    val mergeContainer: String? = null,
    val sourceKey: String? = null,
    val sourcePage: String? = null,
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

/** True when only a part of the file is kept (cut with ffmpeg after the download). */
val DownloadItem.isTrimmed: Boolean get() = trimStartMs > 0 || trimEndMs > 0
