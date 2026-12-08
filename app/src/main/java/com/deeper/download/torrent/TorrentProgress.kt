package com.deeper.download.torrent

import kotlin.math.roundToLong

/**
 * The torrent library's own states, copied here so the logic below never touches the native
 * library and runs in plain unit tests. The engine converts with [fromName] using the name of
 * the library's `TorrentStatus.State`.
 */
enum class EngineState {
    CHECKING_FILES,
    DOWNLOADING_METADATA,
    DOWNLOADING,
    FINISHED,
    SEEDING,
    CHECKING_RESUME_DATA,
    UNKNOWN,
    ;

    /** True once every wanted piece is on disk. (FINISHED means done; SEEDING means done and uploading.) */
    val isDownloadComplete: Boolean get() = this == FINISHED || this == SEEDING

    companion object {
        fun fromName(name: String?): EngineState = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/** One reading of a running torrent. Live values only; nothing here is saved to disk. */
data class TorrentLive(
    val state: EngineState,
    val paused: Boolean,
    val hasError: Boolean,

    val wantedBytes: Long,
    val wantedDoneBytes: Long,
    /** Bytes per second. */
    val downloadRate: Long,
    val peers: Int,
    val seeds: Int,
    /** Payload bytes sent to peers in total. The library keeps it in the resume data, so it survives a restart. */
    val uploadedBytes: Long = 0,
    /** Payload bytes received from peers in total. Kept across restarts like [uploadedBytes]. */
    val downloadedBytes: Long = 0,
    /** Bytes per second being sent to peers. */
    val uploadRate: Long = 0,
    /** Open connections, including ones still being set up ([peers] counts the working ones). */
    val connections: Int = 0,
) {
    val remainingBytes: Long get() = (wantedBytes - wantedDoneBytes).coerceAtLeast(0)

    /** True while the download is complete and the torrent is running, so it is uploading to others. */
    val seeding: Boolean get() = state.isDownloadComplete && !paused && !hasError

    /** Uploaded divided by downloaded, see [TorrentProgress.shareRatio]. */
    val ratio: Double get() = TorrentProgress.shareRatio(uploadedBytes, downloadedBytes, wantedBytes)
}

/** Pure rules that turn library readings into what the app stores and shows. */
object TorrentProgress {
    /** Longest remaining time worth showing. Beyond this the estimate is meaningless. */
    private const val MAX_ETA_SECONDS = 30L * 24 * 3600

    /** Progress is written to disk at most this often while only the byte count changes. */
    const val SAVE_INTERVAL_MS = 5_000L

    /** A finished torrent keeps seeding until uploaded / downloaded reaches this, then it is exported. */
    const val SEED_RATIO = 1.0

    /**
     * The phase a record should be in after [live] was read.
     *
     * EXPORTING and COMPLETED are never left by a reading: only the exporter moves a record on
     * from them. A finished download keeps its phase (DOWNLOADING, or PAUSED when it is paused)
     * while it seeds, and moves to EXPORTING once its [shareRatio] reaches [SEED_RATIO]. Seeding
     * is read from [TorrentLive.seeding] and [TorrentLive.ratio].
     */
    fun phaseFor(current: TorrentPhase, live: TorrentLive): TorrentPhase {
        if (current == TorrentPhase.COMPLETED || current == TorrentPhase.EXPORTING) return current
        if (live.hasError) return TorrentPhase.ERROR
        if (live.state.isDownloadComplete) {
            if (live.ratio >= SEED_RATIO) return TorrentPhase.EXPORTING
            return if (live.paused) current else TorrentPhase.DOWNLOADING
        }
        if (live.paused) return TorrentPhase.PAUSED
        return when (live.state) {
            EngineState.DOWNLOADING_METADATA -> TorrentPhase.FETCHING_METADATA

            EngineState.CHECKING_FILES, EngineState.CHECKING_RESUME_DATA -> TorrentPhase.CHECKING
            EngineState.DOWNLOADING -> TorrentPhase.DOWNLOADING
            else -> current
        }
    }

    /**
     * Uploaded divided by downloaded. When nothing was downloaded (the files were already complete
     * or the counters were lost) the torrent's size stands in for it, so the ratio is never infinite.
     * Zero when neither is known.
     */
    fun shareRatio(uploadedBytes: Long, downloadedBytes: Long, totalBytes: Long): Double {
        val base = if (downloadedBytes > 0) downloadedBytes else totalBytes
        if (base <= 0) return 0.0
        return uploadedBytes.coerceAtLeast(0).toDouble() / base
    }

    /** Seconds left, 0 when nothing is left, or null when it cannot be told (no speed, or absurdly long). */
    fun etaSeconds(remainingBytes: Long, bytesPerSecond: Long): Long? {
        if (remainingBytes <= 0) return 0
        if (bytesPerSecond <= 0) return null
        val seconds = remainingBytes / bytesPerSecond + if (remainingBytes % bytesPerSecond != 0L) 1 else 0
        return if (seconds > MAX_ETA_SECONDS) null else seconds
    }

    /**
     * Whether [next] is worth writing to disk now. Any change of phase, size, name, error or export
     * location is saved right away; a change of the downloaded byte count only every
     * [SAVE_INTERVAL_MS], so the list file is not rewritten every second.
     */
    fun shouldSave(lastSaved: TorrentRecord, next: TorrentRecord, lastSavedAtMs: Long, nowMs: Long): Boolean {
        if (lastSaved.phase != next.phase ||
            lastSaved.name != next.name ||
            lastSaved.totalBytes != next.totalBytes ||
            lastSaved.files.size != next.files.size ||
            lastSaved.errorMessage != next.errorMessage ||
            lastSaved.exportedPath != next.exportedPath
        ) {
            return true
        }
        if (lastSaved.doneBytes == next.doneBytes) return false
        // A clock that jumped backwards must not stop saving.
        return nowMs < lastSavedAtMs || nowMs - lastSavedAtMs >= SAVE_INTERVAL_MS

    }
}

/**
 * Smooths the speed shown to the user (exponential moving average) so the number does not jump
 * with every reading. [alpha] is how much a new reading counts: 1.0 means no smoothing.
 */
class SpeedSmoother(private val alpha: Double = 0.3) {
    private var value = 0.0
    private var started = false

    init {
        require(alpha > 0.0 && alpha <= 1.0) { "alpha must be in (0, 1]" }
    }

    /** Adds a reading in bytes per second and returns the smoothed speed. */
    fun add(sample: Long): Long {
        val s = sample.coerceAtLeast(0).toDouble()
        if (!started) {
            value = s
            started = true
        } else {
            value = alpha * s + (1 - alpha) * value
        }
        return value.roundToLong()
    }

    fun reset() {
        value = 0.0
        started = false
    }
}
