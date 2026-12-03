package com.deeper.download.core

/**
 * The speed limit that applies to one download, from the app-wide limit and the
 * per-download limit (the engine's `RateLimiter` is fed from settings like these).
 * Limits are bytes per second, and 0 means "no limit": when both are set, the
 * smaller (stricter) one wins; when only one is set, that one applies; both 0
 * returns 0 (unlimited). Negative values count as 0.
 */
fun effectiveSpeedLimit(globalLimitBps: Long, perItemLimitBps: Long): Long {
    val global = globalLimitBps.coerceAtLeast(0)
    val perItem = perItemLimitBps.coerceAtLeast(0)
    return when {
        global == 0L -> perItem
        perItem == 0L -> global
        else -> minOf(global, perItem)
    }
}

/**
 * How many bytes a download may transfer in one interval of [intervalMs]
 * milliseconds under a limit of [limitBps] bytes per second — the token-bucket
 * refill amount for a rate limiter. A limit of 0 (or negative) means unlimited
 * and returns [Long.MAX_VALUE]; a non-positive interval allows nothing.
 * The multiplication saturates at [Long.MAX_VALUE] instead of overflowing.
 */
fun bytesAllowedForInterval(limitBps: Long, intervalMs: Long): Long {
    if (limitBps <= 0) return Long.MAX_VALUE
    if (intervalMs <= 0) return 0
    val wholeSeconds = intervalMs / 1000
    val restMs = intervalMs % 1000
    val fromSeconds = saturatingMultiply(limitBps, wholeSeconds)
    val fromRest = saturatingMultiply(limitBps, restMs) / 1000
    return if (fromSeconds > Long.MAX_VALUE - fromRest) Long.MAX_VALUE else fromSeconds + fromRest
}

/** a * b, pinned to [Long.MAX_VALUE] when the true product would overflow. Inputs are non-negative here. */
private fun saturatingMultiply(a: Long, b: Long): Long =
    if (a != 0L && b > Long.MAX_VALUE / a) Long.MAX_VALUE else a * b
