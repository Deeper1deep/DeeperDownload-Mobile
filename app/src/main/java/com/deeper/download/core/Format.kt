package com.deeper.download.core

import java.util.Locale

/** Human-readable sizes, speeds and times. Always Latin digits so numbers stay readable in RTL. */
object Format {
    fun bytes(n: Long): String {
        if (n < 0) return "?"
        if (n < 1024) return "$n B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = n.toDouble()
        var i = -1
        do {
            value /= 1024.0
            i++
        } while (value >= 1024.0 && i < units.lastIndex)
        val pattern = if (value >= 100) "%.0f %s" else "%.1f %s"
        return String.format(Locale.US, pattern, value, units[i])
    }

    fun speed(bytesPerSecond: Long): String = bytes(bytesPerSecond.coerceAtLeast(0)) + "/s"

    fun eta(seconds: Long): String {
        if (seconds < 0) return "--:--"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    /** Seconds left, or -1 when it cannot be known yet. */
    fun etaSeconds(done: Long, total: Long, bytesPerSecond: Long): Long =
        if (total <= 0 || bytesPerSecond <= 0 || done >= total) -1 else (total - done) / bytesPerSecond
}
