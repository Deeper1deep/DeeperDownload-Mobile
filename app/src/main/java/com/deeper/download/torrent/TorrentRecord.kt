package com.deeper.download.torrent

/**
 * Where a torrent is in its life. The names are written to disk, so never rename one.
 */
enum class TorrentPhase {
    /** Added by magnet link; the file list is not known yet. */
    FETCHING_METADATA,

    /** Checking the files already on disk (after a restart or a resume). */
    CHECKING,

    DOWNLOADING,

    /** Stopped by the user. Stays stopped after a restart. */
    PAUSED,

    /** Every piece is downloaded; the files are being copied to the public Download folder. */
    EXPORTING,

    COMPLETED,

    ERROR;

    /** True while the torrent should be loaded in the torrent session. */
    val isLive: Boolean get() = this == FETCHING_METADATA || this == CHECKING || this == DOWNLOADING

    /** Records in this phase are put back into the session when the app starts. */
    val resumesOnStart: Boolean get() = isLive

    /** Nothing more will happen to a torrent in this phase unless the user acts. */
    val isFinal: Boolean get() = this == COMPLETED || this == ERROR

}

/**
 * Everything about one torrent that must survive an app restart. The live numbers (speed, peers)
 * are not part of it; they come from the torrent session while it runs.
 *
 * [infoHash] (40 lowercase hex characters) is the identity: adding the same torrent twice gives
 * the same record.
 */
data class TorrentRecord(
    val infoHash: String,
    /** Also the name of the folder it is exported to, so it never contains a path separator. */
    val name: String,
    /** The magnet link it was added with, or null when it was added from a `.torrent` file. */
    val magnet: String? = null,
    /** True when the store keeps a copy of the `.torrent` file for this record. */
    val hasTorrentFile: Boolean = false,
    val phase: TorrentPhase = TorrentPhase.FETCHING_METADATA,
    /** Empty until the metadata is known. */
    val files: List<TorrentFile> = emptyList(),
    val isMultiFile: Boolean = false,
    val totalBytes: Long = 0,
    val doneBytes: Long = 0,
    val createdAt: Long = 0,
    val completedAt: Long? = null,
    /** Short readable reason, only set in [TorrentPhase.ERROR]. */
    val errorMessage: String? = null,
    /** Where the finished files ended up, as shown to the user. Only set when exported. */
    val exportedPath: String? = null,
) {
    val hasMetadata: Boolean get() = files.isNotEmpty()


    /** 0..1. Zero while the size is unknown. */
    val progress: Float
        get() = if (totalBytes <= 0) 0f else (doneBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat()

    /** Fills in name, files and sizes once the metadata is known. Progress is kept. */
    fun withMetadata(meta: TorrentMeta): TorrentRecord = copy(
        name = meta.name,
        files = meta.files,
        isMultiFile = meta.isMultiFile,
        totalBytes = meta.totalSize,
        doneBytes = doneBytes.coerceIn(0, meta.totalSize),
    )

    fun withProgress(done: Long, total: Long): TorrentRecord {
        val t = if (total > 0) total else totalBytes
        return copy(totalBytes = t, doneBytes = if (t > 0) done.coerceIn(0, t) else 0)
    }

    fun withPhase(next: TorrentPhase): TorrentRecord =
        if (next == TorrentPhase.ERROR) copy(phase = next) else copy(phase = next, errorMessage = null)

    fun failed(message: String): TorrentRecord = copy(phase = TorrentPhase.ERROR, errorMessage = message)

    companion object {
        private const val MAX_NAME = 120

        /** For a magnet link. The name is only a guess until the metadata arrives. */
        fun fromMagnet(link: MagnetLink, rawMagnet: String, now: Long): TorrentRecord = TorrentRecord(
            infoHash = link.infoHash,
            name = safeTorrentName(link.displayName, link.infoHash),
            magnet = rawMagnet.trim(),
            phase = TorrentPhase.FETCHING_METADATA,

            createdAt = now,
        )

        /** For a `.torrent` file: everything is known from the start. */
        fun fromTorrent(meta: TorrentMeta, now: Long): TorrentRecord = TorrentRecord(
            infoHash = meta.infoHash,
            name = meta.name,
            hasTorrentFile = true,
            phase = TorrentPhase.DOWNLOADING,
            files = meta.files,
            isMultiFile = meta.isMultiFile,
            totalBytes = meta.totalSize,
            createdAt = now,
        )

        /**
         * A name that is safe as one folder name: no separators, no control characters, never empty,
         * never "." or "..", and not longer than [MAX_NAME] characters.
         */
        fun safeTorrentName(raw: String?, infoHash: String): String {
            val cleaned = (raw ?: "")
                .map { if (it == '/' || it == '\\' || it.code < 32 || it.code == 127) '_' else it }
                .joinToString("")
                .trim()
                .take(MAX_NAME)
                .trim()
            return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "torrent-" + infoHash.take(8) else cleaned
        }
    }
}
