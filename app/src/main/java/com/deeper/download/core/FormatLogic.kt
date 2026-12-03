package com.deeper.download.core

import java.util.Locale

/**
 * Human-readable sizes, speeds and remaining times, in the plain forms chosen for
 * these helpers (the existing `Format` object formats some of these differently,
 * e.g. clock-style ETAs; these are the "45s" / "3m 20s" word forms).
 *
 * Sizes are 1024-based with the units B, KB, MB, GB — anything larger stays in GB.
 * Values below 1 KB print without a decimal (`512 B`); larger values print with
 * exactly one decimal (`1.5 MB`). Negative sizes count as 0.
 */
fun formatBytes(bytes: Long): String {
    val n = bytes.coerceAtLeast(0)
    if (n < 1024) return "$n B"
    val units = arrayOf("KB", "MB", "GB")
    var value = n.toDouble() / 1024.0
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

/** A speed is just a size per second: `formatSpeed(1572864)` is `"1.5 MB/s"`. */
fun formatSpeed(bytesPerSec: Long): String = formatBytes(bytesPerSec) + "/s"

/**
 * Estimated time left, from the bytes remaining and the current speed.
 * Returns `"--"` when the speed is 0 or negative (unknown — no estimate is
 * possible), `"0s"` when nothing remains, and otherwise the duration in the
 * largest useful units: `"45s"`, `"3m 20s"`, `"1h 5m"` (seconds are dropped
 * once hours are shown). The duration is rounded up, so a partly-used second
 * still counts.
 */
fun formatEta(remainingBytes: Long, bytesPerSec: Long): String {
    if (bytesPerSec <= 0) return "--"
    val remaining = remainingBytes.coerceAtLeast(0)
    if (remaining == 0L) return "0s"
    val seconds = (remaining + bytesPerSec - 1) / bytesPerSec
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}
