package com.deeper.download.core

/**
 * The browser context one download or extraction belongs to: which page it
 * came from, which User-Agent the browser is currently sending, and whether
 * the originating tab was incognito. Runtime-only — it is never persisted
 * and never contains a cookie value. On resume, callers re-derive it from
 * the stored referer URL plus the live User-Agent snapshot.
 *
 * One immutable object per request chain. A sub-request (a variant playlist
 * resolved from a master, a segment resolved from a media playlist) derives
 * its own context with [forSubrequest], so the playlist it was resolved from
 * — not the original page — becomes the referrer for that hop. The HTTP
 * interceptor is the only place that turns a context into headers, and it
 * does so per redirect hop (see `RequestContextInterceptor`).
 *
 * Cookie values are deliberately not here. The interceptor asks the
 * [CookieSource] for the cookies matching each hop's own URL, so a cookie
 * scoped to one host is never copied onto a request to another host.
 */
data class RequestContext(
    /** Page the request belongs to (watch page / video page), fragment stripped, or null. */
    val pageUrl: String?,
    /** UA to send; null means "use the provider snapshot, then the fixed fallback". Captured on the main thread. */
    val userAgent: String?,
    /** True when the originating tab was incognito. Recorded, not enforced: the WebView cookie store is shared by the whole app, so the interceptor cannot separate incognito cookies from normal ones (see the interceptor's notes). */
    val incognito: Boolean = false,
    /** The URL whose origin/referrer rules this request chain follows; defaults to [pageUrl]. */
    val chainUrl: String? = null,
    /**
     * False for extractor (API-style) requests, which must never carry an
     * `Origin` header. True everywhere else, where the interceptor sends
     * `Origin` only for cross-origin hops (see the interceptor).
     */
    val sendOrigin: Boolean = true,
    /**
     * The per-download store of cookies captured from `Set-Cookie`
     * responses during this download (see [ScopedCookieStore]). The
     * interceptor consults it for this chain only; it is never written
     * into the shared WebView store and never shared with another
     * download. Null when the request has no scoped download.
     */
    val scopedCookies: ScopedCookieStore? = null,
    /**
     * True when the caller (the extractor) set a `Referer` of its own and
     * that header must win over the tag's referer. The interceptor keeps
     * the caller's Referer verbatim but still applies the scoped UA (only
     * when the caller set none) and per-hop cookies. False everywhere
     * else, where the tag's referer rules.
     */
    val preserveCallerReferer: Boolean = false,
    /**
     * Headers the video-page reader (yt-dlp) said this file needs: user agent, referer, and the
     * cookies it collected for the address. Applied after every other rule, on every hop of the
     * chain, except `Cookie`, which only goes to the hosts in [extraHeaderHosts] (same site).
     */
    val extraHeaders: Map<String, String> = emptyMap(),
    /** Hosts the files live on; the `Cookie` of [extraHeaders] is only sent to their own site. */
    val extraHeaderHosts: Set<String> = emptySet(),
) {
    /** The referrer for the current chain link: the chain URL, fragment stripped, or null. */
    val referer: String? get() = (chainUrl ?: pageUrl)?.trim()?.substringBefore('#')?.takeIf { it.isNotEmpty() }

    /** `https://host[:port]` of the current chain link, or null when it is not an http(s) address. */
    val origin: String? get() = RequestHeaders.originOf(chainUrl ?: pageUrl)

    /** The context for a sub-request resolved from [resolvedFromUrl] (a playlist URL, for example). */
    fun forSubrequest(resolvedFromUrl: String): RequestContext = copy(chainUrl = resolvedFromUrl)

    /**
     * The header map the old frozen-context call sites produced, for the
     * request sites that cannot go through OkHttp (the preview player).
     * Same semantics as [RequestHeaders.build]: full Referer plus Origin
     * whenever a page URL is known. OkHttp sites must use the tag +
     * interceptor instead, which downgrades Referer/Origin per hop.
     */
    fun toHeaders(): Map<String, String> = RequestHeaders.build(pageUrl, userAgent)

    /**
     * The headers for one non-OkHttp fetch of [targetUrl] (preview player, thumbnail) under this
     * context: the interceptor's per-hop Referer/Origin policy for that hop, never a Cookie (D22).
     * Unlike [toHeaders], the Referer is downgraded cross-origin and Origin is only sent
     * cross-origin (and never when [sendOrigin] is false).
     */
    fun previewHeaders(targetUrl: String): Map<String, String> =
        RequestHeaders.previewHeaders(pageUrl, userAgent, targetUrl, sendOrigin)

    companion object {
        /** Rebuilds a context from a header map produced by [RequestHeaders.build] or [toHeaders]. */
        fun fromHeaders(headers: Map<String, String>): RequestContext {
            fun header(name: String): String? =
                headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            return RequestContext(pageUrl = header("Referer"), userAgent = header("User-Agent"))
        }
    }
}

/** The live browser context, updated on the main thread when the active tab, page, or UA changes. */
interface RequestContextProvider {
    var current: RequestContext?
}

/** The production provider: a single `@Volatile` snapshot, read from OkHttp threads. */
class VolatileRequestContextProvider : RequestContextProvider {
    @Volatile
    override var current: RequestContext? = null
}

/**
 * Something that can answer "which cookies does this address have", without
 * exposing cookie values to callers. The production implementation delegates
 * to `android.webkit.CookieManager`; tests use a fake. A returned value is
 * only ever set as a `Cookie` header for that same URL — it is never logged,
 * persisted, or shown.
 */
fun interface CookieSource {
    /** The `Cookie` header value for [url], or null/blank when there is none. Must never throw. */
    fun cookiesFor(url: String): String?
}

/**
 * The extractor's request context, scoped to one extraction on one thread.
 *
 * NewPipe's `Downloader` receives only the extractor's own `Request`, so the
 * video page URL cannot travel as a parameter. [NewPipeYouTubeSource.fetch]
 * sets this holder for the duration of the synchronous `StreamInfo.getInfo`
 * call (try/finally, always cleared) and `NewPipeDownloader` reads it.
 * A `ThreadLocal` — not a shared volatile — so a sheet extraction and an
 * add-link extraction running on different I/O threads cannot race each
 * other's page URL. Never set outside `NewPipeYouTubeSource.fetch`.
 */
object ExtractorContext {
    private val holder = ThreadLocal<RequestContext?>()

    /** The context for the extraction running on this thread, or null. */
    val current: RequestContext? get() = holder.get()

    /** Runs [block] with [context] as this thread's extractor context, clearing it afterwards even on failure. */
    fun <T> runWith(context: RequestContext, block: () -> T): T {
        val previous = holder.get()
        holder.set(context)
        try {
            return block()
        } finally {
            holder.set(previous)
        }
    }
}
