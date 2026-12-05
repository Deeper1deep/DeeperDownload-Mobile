package com.deeper.download.engine

import android.webkit.CookieManager
import com.deeper.download.core.CookieSource
import com.deeper.download.core.RateLimiter
import com.deeper.download.core.RequestContextProvider
import com.deeper.download.core.RequestSecurity
import com.deeper.download.core.ResourceLimits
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
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Threads for blocking network and disk work. The pool is bounded (see [ResourceLimits.ioThreads]):
 * it holds one thread for every connection the downloader may open plus a few spare, so parallel
 * connections never starve each other, but a long queue cannot create threads without limit.
 * Idle threads time out.
 */
object Io {
    val dispatcher: CoroutineDispatcher = run {
        val size = ResourceLimits.ioThreads(ResourceLimits.isLowMemory(Runtime.getRuntime().maxMemory()))
        ThreadPoolExecutor(size, size, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { runnable ->
            Thread(runnable, "deeper-io").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()
    }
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

    /** The fallback User-Agent: the WebView provider's own, once known. */
    val USER_AGENT: String get() = userAgent

    /**
     * The browser's cookies, read from the WebView store for one URL at a
     * time. `CookieManager` applies domain/path/expiry/`Secure` scoping
     * itself; a failure yields no cookies rather than a crash, as before.
     * The value is only ever handed to the interceptor, which sets it as
     * that hop's `Cookie` header over HTTPS — it is never logged or stored.
     */
    class WebViewCookieSource : CookieSource {
        override fun cookiesFor(url: String): String? =
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    }

    /**
     * HTTP/1.1 on purpose: with HTTP/2 every parallel request would share one TCP connection,
     * which defeats downloading one file over several connections.
     *
     * Request context (Referer/Origin/cookies) is applied by
     * [RequestContextInterceptor] as a network interceptor, so it runs per
     * redirect hop; User-Agent alone is also applied once per call by an
     * application interceptor below, before OkHttp's BridgeInterceptor
     * can fill in its own default. Callers with no [provider]/[cookieSource] (unit tests,
     * and any code that has no browser session) get the fixed User-Agent
     * fallback only and no cookies — production must pass both, via
     * `DeeperApp`, so downloads never silently fall back to a client
     * without the browser session.
     */
    fun newClient(
        provider: RequestContextProvider? = null,
        cookieSource: CookieSource? = null,
    ): OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(40, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(RequestContextInterceptor.applyUserAgent(chain.request(), provider?.current))
        }
        .guardRedirects()
        .addNetworkInterceptor(RequestContextInterceptor(provider, cookieSource))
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
        withContext(Io.dispatcher) {
            try {
                call.execute().use(block)
            } catch (e: java.io.IOException) {
                // Cancelling the call closes the socket mid-read: that is a cancellation, not a network failure.
                if (call.isCanceled()) throw CancellationException("cancelled").also { it.initCause(e) }
                throw e
            }
        }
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

/** A redirect the app refused to follow (see [RequestSecurity.checkRedirect]). Not retried: the answer would be the same. */
class BlockedRedirectException(val reason: RequestSecurity.RedirectVerdict) : IOException("Redirect blocked: $reason")

/** Remembers the address a call started at, so a later redirect hop can tell whether the host changed. */
private class CallOrigin(val url: String)

/**
 * Enforces [RequestSecurity] on every hop of a call, redirects included. Cookies themselves are added
 * by the per-hop request-context interceptor (HTTPS only); this guard adds the rest:
 *
 * - on plain HTTP, and after a redirect to another host, `Cookie`, `Authorization` and
 *   `Proxy-Authorization` are removed;
 * - a redirect that downgrades to HTTP, leaves http(s) or points a public host at a local address
 *   throws [BlockedRedirectException].
 */
fun OkHttpClient.Builder.guardRedirects(): OkHttpClient.Builder {
    addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(
            if (request.tag(CallOrigin::class.java) != null) {
                request
            } else {
                request.newBuilder().tag(CallOrigin::class.java, CallOrigin(request.url.toString())).build()
            },
        )
    }
    addNetworkInterceptor { chain ->
        val request = chain.request()
        val url = request.url.toString()
        val origin = request.tag(CallOrigin::class.java)?.url
        val otherHost = origin != null && !RequestSecurity.sameHost(origin, url)
        val outgoing =
            if (!RequestSecurity.mayCarryCredentials(url) || otherHost) {
                val builder = request.newBuilder()
                RequestSecurity.CREDENTIAL_HEADERS.forEach { builder.removeHeader(it) }
                builder.build()
            } else {
                request
            }
        val response = chain.proceed(outgoing)
        if (response.isRedirect) {
            val location = response.header("Location")
            // HttpUrl.resolve returns null for non-web schemes; check the raw target so those are blocked too.
            val target = location?.let { request.url.resolve(it)?.toString() ?: it }
            if (target != null) {
                val verdict = RequestSecurity.checkRedirect(url, target)
                if (verdict != RequestSecurity.RedirectVerdict.ALLOW) {
                    response.close()
                    throw BlockedRedirectException(verdict)
                }
            }
        }
        response
    }
    return this
}
