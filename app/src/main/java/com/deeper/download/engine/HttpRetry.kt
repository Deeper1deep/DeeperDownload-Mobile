package com.deeper.download.engine

import com.deeper.download.core.parseRetryAfterMs
import com.deeper.download.core.retryDelayMs
import com.deeper.download.core.shouldRetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.Response
import kotlin.random.Random

/** How many times a request that got 408/429/5xx is repeated before the download fails. */
internal const val MAX_HTTP_RETRIES = 4

/** The error for a bad HTTP answer, carrying the server's `Retry-After` when it sent one. */
internal fun statusError(
    resp: Response,
    stage: String? = null,
    requestUrl: String? = null,
): SegmentedDownloader.HttpStatusException =
    SegmentedDownloader.HttpStatusException(
        resp.code,
        parseRetryAfterMs(resp.header("Retry-After"), System.currentTimeMillis()),
        stage = stage,
        requestUrl = requestUrl ?: resp.request.url.toString(),
    )

/**
 * Runs a GET ([block]) and repeats it when the server answers 408, 429 or 5xx, waiting with
 * jittered backoff (or the server's `Retry-After`). Only those statuses repeat; every other
 * 4xx (403, 404, 410 ...) is thrown at once. Network errors are left to the callers' own loops.
 * After [maxRetries] repeats the last error is thrown, and the engine records it as `http:<code>`.
 * Only for idempotent requests: the block must be safe to run again.
 */
internal suspend fun <T> withHttpRetry(
    maxRetries: Int = MAX_HTTP_RETRIES,
    wait: suspend (Long) -> Unit = { delay(it) },
    block: suspend () -> T,
): T {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SegmentedDownloader.HttpStatusException) {
            if (!shouldRetry(e.code, attempt, maxRetries)) throw e
            wait(retryDelayMs(attempt, e.retryAfterMs, Random.nextDouble()))
            attempt++
        }
    }
}
