package com.deeper.download.engine

import com.deeper.download.core.RateLimiter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Threads for blocking network and disk work. Grows as needed so many parallel connections never starve each other. */
object Io {
    val dispatcher: CoroutineDispatcher = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "deeper-io").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}

object Http {
    /**
     * The mobile User-Agent of the device's own WebView provider, set once at start-up (see DeeperApp).
     * Until then, and only if the provider cannot be read, a neutral agent without any browser version is used,
     * so the app never claims to be a Chromium release it is not.
     */
    /** Internal marker (never sent to a server): the request must not receive the normal profile's cookies. */
    const val NO_COOKIES_HEADER = "X-Deeper-No-Cookies"

    @Volatile
    var userAgent: String =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"

    /**
     * HTTP/1.1 on purpose: with HTTP/2 every parallel request would share one TCP connection,
     * which defeats downloading one file over several connections.
     */
    fun newClient(): OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(40, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(
                if (request.header("User-Agent") == null) {
                    request.newBuilder().header("User-Agent", userAgent).build()
                } else {
                    request
                },
            )
        }
        .build()
}

/**
 * Runs the call on the I/O threads and cancels the network request the moment the coroutine is cancelled,
 * so a blocked read stops right away instead of waiting for a timeout.
 */
internal suspend fun <T> Call.executeCancellable(block: (Response) -> T): T = coroutineScope {
    val call = this@executeCancellable
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            call.cancel()
        }
    }
    try {
        withContext(Io.dispatcher) { call.execute().use(block) }
    } finally {
        watcher.cancel()
    }
}

/** Waits as long as the speed limits require, in short slices so pausing stays instant. */
internal fun throttle(limiters: List<RateLimiter>, bytes: Int, job: Job) {
    if (limiters.isEmpty()) return
    var wait = 0L
    for (l in limiters) wait = maxOf(wait, l.reserve(bytes))
    while (wait > 0) {
        if (!job.isActive) throw CancellationException("cancelled")
        val slice = minOf(wait, 100L)
        Thread.sleep(slice)
        wait -= slice
    }
}
