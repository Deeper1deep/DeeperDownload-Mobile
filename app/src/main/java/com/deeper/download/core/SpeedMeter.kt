package com.deeper.download.core

/** Smooths a growing byte counter into a steady bytes-per-second figure. */
class SpeedMeter(
    private val alpha: Double = 0.3,
    private val minIntervalMs: Long = 200,
) {
    private var lastBytes = -1L
    private var lastTimeMs = 0L
    private var smoothed = 0.0

    fun reset(bytes: Long, nowMs: Long) {
        lastBytes = bytes
        lastTimeMs = nowMs
        smoothed = 0.0
    }

    fun update(bytes: Long, nowMs: Long): Long {
        if (lastBytes < 0) {
            reset(bytes, nowMs)
            return 0
        }
        val dt = nowMs - lastTimeMs
        if (dt < minIntervalMs) return smoothed.toLong()
        val instant = (bytes - lastBytes) * 1000.0 / dt
        smoothed = if (smoothed == 0.0) instant else smoothed * (1 - alpha) + instant * alpha
        lastBytes = bytes
        lastTimeMs = nowMs
        return smoothed.toLong().coerceAtLeast(0)
    }
}
