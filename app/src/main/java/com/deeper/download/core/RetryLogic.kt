package com.deeper.download.core

/**
 * How long to wait before retry attempt [attempt] (0 is the first retry):
 * exponential backoff, `baseMs * 2^attempt`, capped at [maxMs].
 * With the defaults that is 2s, 4s, 8s, 16s, 32s, then 60s for every later attempt.
 * A negative [attempt] counts as 0. The doubling is done step by step and stops at
 * the cap, so even huge attempt numbers cannot overflow.
 */
fun nextRetryDelayMs(attempt: Int, baseMs: Long = 2000, maxMs: Long = 60000): Long {
    val steps = attempt.coerceAtLeast(0)
    var delay = baseMs.coerceAtLeast(0)
    var i = 0
    while (i < steps) {
        if (delay >= maxMs) return maxMs
        delay = if (delay > Long.MAX_VALUE / 2) Long.MAX_VALUE else delay * 2
        i++
    }
    return minOf(delay, maxMs)
}

/**
 * Whether a failed download should be retried at all. [attempt] is the retry
 * number being considered (0 is the first retry); once [attempt] reaches
 * [maxAttempts] the answer is always false.
 *
 * Retryable: no HTTP status at all ([httpStatus] is null — a network error such
 * as a timeout or a dropped connection), 408 (request timeout), 429 (throttled),
 * and any 5xx (server trouble). Everything else is final — in particular 403,
 * 404 and 410 (a dead link needs the refresh flow, not a retry) and all other
 * 4xx, plus success and redirect statuses, which are not failures to retry.
 */
fun shouldRetry(httpStatus: Int?, attempt: Int, maxAttempts: Int): Boolean {
    if (attempt >= maxAttempts) return false
    return when {
        httpStatus == null -> true
        httpStatus == 408 || httpStatus == 429 -> true
        httpStatus in 500..599 -> true
        else -> false
    }
}
