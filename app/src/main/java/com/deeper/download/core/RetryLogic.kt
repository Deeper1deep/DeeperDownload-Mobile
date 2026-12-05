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

/** The longest pause we accept from a server's `Retry-After`; anything bigger is cut to this. */
const val MAX_RETRY_AFTER_MS = 120_000L

/**
 * Reads a `Retry-After` header into milliseconds from now. It is either a whole number of
 * seconds ("120") or an HTTP date ("Wed, 21 Oct 2015 07:28:00 GMT"); a date in the past
 * means "no wait" (0). Missing, blank, negative or unreadable values give null, so the
 * caller falls back to its own backoff. The result is cut to [MAX_RETRY_AFTER_MS].
 */
fun parseRetryAfterMs(header: String?, nowMs: Long): Long? {
    val text = header?.trim().orEmpty()
    if (text.isEmpty()) return null
    val seconds = text.toLongOrNull()
    if (seconds != null) {
        if (seconds < 0) return null
        return if (seconds > MAX_RETRY_AFTER_MS / 1000) MAX_RETRY_AFTER_MS else seconds * 1000
    }
    val date = try {
        java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("GMT")
            isLenient = false
        }.parse(text)
    } catch (e: java.text.ParseException) {
        null
    } ?: return null
    return (date.time - nowMs).coerceIn(0, MAX_RETRY_AFTER_MS)
}

/**
 * How long to wait before retry [attempt] (0 is the first retry).
 *
 * When the server sent a usable `Retry-After` ([retryAfterMs] not null) that is the wait, cut
 * to [MAX_RETRY_AFTER_MS] — the server knows best. Otherwise it is the exponential backoff from
 * [nextRetryDelayMs] with "equal jitter": half of it fixed plus a random half, so the result is
 * always between half and all of the backoff, and many connections do not retry in lockstep.
 * [random] is a number in [0, 1) (injected so tests are exact).
 */
fun retryDelayMs(attempt: Int, retryAfterMs: Long?, random: Double): Long {
    if (retryAfterMs != null) return retryAfterMs.coerceIn(0, MAX_RETRY_AFTER_MS)
    val backoff = nextRetryDelayMs(attempt)
    val half = backoff / 2
    val r = random.coerceIn(0.0, 0.999999)
    return half + (half * r).toLong() + (backoff - half * 2)
}

/**
 * A 416 answer to a resume request means the partial file does not fit what the server has now
 * (the file changed or shrank). Starting that download over once is right; doing it again would
 * only loop. Nothing is restarted when there was nothing downloaded yet.
 */
fun shouldRestartOn416(httpStatus: Int, downloadedBytes: Long, alreadyRestarted: Boolean): Boolean =
    httpStatus == 416 && downloadedBytes > 0 && !alreadyRestarted
