package com.deeper.download.core

/**
 * Download progress as a whole percent, 0–100.
 *
 * - An unknown or non-positive [total] gives 0 — there is nothing to measure
 *   against (this is also what an indeterminate progress bar should show).
 * - A non-positive [downloaded] gives 0, and [downloaded] at or above [total]
 *   clamps to 100.
 * - The multiplication is done with [java.math.BigInteger], so byte counts
 *   near [Long.MAX_VALUE] stay exact — a plain `downloaded * 100` would
 *   overflow, and floating point would round (MAX_VALUE - 1) / MAX_VALUE
 *   up to a false 100.
 */
fun progressPercent(downloaded: Long, total: Long): Int {
    if (total <= 0) return 0
    if (downloaded <= 0) return 0
    if (downloaded >= total) return 100
    return java.math.BigInteger.valueOf(downloaded)
        .multiply(java.math.BigInteger.valueOf(100))
        .divide(java.math.BigInteger.valueOf(total))
        .toInt()
}

/**
 * Whether a download can honestly be resumed instead of restarted — the same
 * conditions the engine's resume relies on: the server must advertise range
 * support with an `Accept-Ranges` value of exactly `"bytes"` (letter case and
 * surrounding spaces ignored), there must be a validator (ETag or Last-Modified)
 * to prove the file did not change, and the total size must be known.
 */
fun isResumable(acceptRanges: String?, hasValidator: Boolean, totalKnown: Boolean): Boolean =
    acceptRanges?.trim()?.equals("bytes", ignoreCase = true) == true && hasValidator && totalKnown
