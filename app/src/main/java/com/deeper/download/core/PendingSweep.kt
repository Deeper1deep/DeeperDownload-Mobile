package com.deeper.download.core

/** Housekeeping for half-written files left in the system's Downloads collection. */
object PendingSweep {

    /** How long an unfinished download entry is kept by the system before it may delete it. */
    const val PENDING_KEEP_SECONDS = 7L * 24 * 3600

    /** An entry younger than this is never swept, so one being created right now is not touched. */
    const val MIN_AGE_SECONDS = 3600L

    data class Row(val id: Long, val addedSeconds: Long)

    /**
     * The pending entries that belong to no download the app still knows about and are old enough
     * to be sure they are abandoned. [liveIds] are the entries of downloads that still exist.
     */
    fun abandoned(rows: List<Row>, liveIds: Set<Long>, nowSeconds: Long): List<Long> =
        rows.filter { it.id !in liveIds && nowSeconds - it.addedSeconds >= MIN_AGE_SECONDS }.map { it.id }

    /** The numeric id at the end of a MediaStore address such as `content://media/external/downloads/42`. */
    fun idOf(ref: String): Long? {
        if (!ref.startsWith("content://")) return null
        return ref.substringBefore('?').trimEnd('/').substringAfterLast('/').toLongOrNull()
    }
}
