package com.deeper.download.core

/** Splits a file into fixed-size pieces that parallel connections take one after another. */
object ChunkPlan {
    const val MAX_CONNECTIONS = 32
    const val MIN_CHUNK = 512L * 1024
    const val MAX_CHUNK = 8L * 1024 * 1024

    /** Connection counts offered in settings. */
    val CONNECTION_OPTIONS = listOf(1, 2, 4, 8, 16, 32)
    const val DEFAULT_CONNECTIONS = 16

    /**
     * Picks a piece size that gives every connection several pieces (so fast connections
     * pick up the slack of slow ones) without making pieces too small to be worth a request.
     */
    fun chunkSize(total: Long, connections: Int): Long {
        require(total > 0) { "total must be positive" }
        val c = connections.coerceIn(1, MAX_CONNECTIONS)
        return (total / (c * 4L)).coerceIn(MIN_CHUNK, MAX_CHUNK)
    }

    fun chunkCount(total: Long, chunkSize: Long): Int {
        require(total > 0 && chunkSize > 0)
        return ((total + chunkSize - 1) / chunkSize).toInt()
    }

    fun start(index: Int, chunkSize: Long): Long = index * chunkSize

    /** Exclusive end of the piece. */
    fun end(index: Int, chunkSize: Long, total: Long): Long = minOf(total, (index + 1) * chunkSize)
}
