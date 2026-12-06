package com.deeper.download.engine

import com.deeper.download.core.CookieSource
import com.deeper.download.core.RequestContext
import com.deeper.download.core.RequestContextProvider
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * The one place request context becomes headers. Register as a **network**
 * interceptor on the shared client, so it runs once per redirect hop with
 * that hop's own URL — a frozen header map set once per download cannot do
 * that, and an application interceptor runs only once per call.
 *
 * The one exception is `User-Agent`: it is hop-invariant, so it is also
 * applied once per call by an application interceptor (see
 * `applyUserAgent`, wired in `Http.newClient`), which runs before
 * OkHttp's `BridgeInterceptor` — otherwise Bridge would fill in
 * `okhttp/<version>` first and the network interceptor's
 * only-when-absent UA logic would never fire on the wire. Referer,
 * Origin, and Cookie stay network-only, per hop.
 *
 * Per hop, from the [RequestContext] carried as the request's tag (falling
 * back to the [RequestContextProvider] snapshot only for the User-Agent):
 *
 * - `User-Agent`: the tag's UA, falling back to the snapshot's UA and
 *   then the fixed fallback, applied only when the request carries none.
 *   A UA the caller already set (an extractor header, a provider header)
 *   is never replaced — on a redirect follow-up the value the previous
 *   hop set is simply carried forward unchanged.
 * - `Referer`: only from an explicit tag, never from the snapshot — a
 *   snapshot is the *active tab's* page, and unrelated fetches (filter
 *   lists, thumbnails) must not inherit its address. Same-origin hop: the
 *   full chain URL; cross-origin hop: the chain origin only (the browser's
 *   default referrer policy). A tag with no page URL removes any Referer
 *   the previous hop left behind.
 * - `Origin`: only from an explicit tag, only when the tag allows it
 *   (extractor requests set `sendOrigin = false` and never get one), and
 *   only on cross-origin hops. Same-origin plain GETs do not carry Origin,
 *   as a browser would not send one for them either.
 * - `Cookie`: only over HTTPS, recomputed for each hop's own URL from the
 *   [CookieSource] (the WebView store, via `CookieManager`, in production).
 *   On a tagged request the header is replaced per hop, so a cookie set for
 *   the first hop's host can never leak onto a redirect target on another
 *   host, and a cookie for an `http://` hop is never sent at all — closing
 *   the cleartext forwarding the old interceptor did. A tagged request
 *   also carries the cookies the download itself captured from
 *   `Set-Cookie` responses ([ScopedCookieStore], merged by name with the
 *   download's capture winning); those cookies reach only this
 *   download's chain, never another download, and never an `http://` hop.
 *   On an untagged request an explicit `Cookie` header the caller set is
 *   preserved (no caller in this codebase sets one); an untagged
 *   `http://` hop still loses its Cookie header, because the HTTPS-only
 *   rule wins over preserving a header no caller owns.
 * - `Referer` (extractor exception): when the tag says the caller set its
 *   own Referer (`preserveCallerReferer`), that header is kept verbatim;
 *   the scoped UA and per-hop cookies still apply.
 *
 * Cookie values are never logged, persisted, or copied anywhere except
 * into the hop's own `Cookie` header. The provider snapshot is `@Volatile`
 * and the context is immutable, so no locking is needed. Incognito is
 * recorded on the context but not enforced here: the WebView cookie store
 * is shared by the whole app, so there is no per-tab store to separate;
 * changing that isolation is a separate change.
 *
 * Whether the tag survives OkHttp's redirect follow-ups on this client
 * configuration is not assumed: `RequestContextInterceptorTest` proves it
 * with a two-server MockWebServer redirect chain. If that test ever shows
 * the tag does not survive, redirects must be handled manually in the
 * HLS/segmented fetchers instead of relying on this interceptor.
 */
class RequestContextInterceptor(
    private val provider: RequestContextProvider?,
    private val cookieSource: CookieSource?,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = applyContext(chain.request(), provider?.current, cookieSource)
        return chain.proceed(request)
    }

    companion object {
        /** The UA `applyContext` and the application interceptor agree on: tag, then snapshot, then the fixed fallback. */
        internal fun userAgentFor(tag: RequestContext?, snapshot: RequestContext?): String =
            tag?.userAgent?.takeIf { it.isNotBlank() }
                ?: snapshot?.userAgent?.takeIf { it.isNotBlank() }
                ?: Http.USER_AGENT

        /** Applies only the User-Agent decision to [request]: never replaces a UA the caller already set. */
        internal fun applyUserAgent(request: Request, snapshot: RequestContext?): Request {
            if (request.header("User-Agent") != null) return request
            return request.newBuilder()
                .header("User-Agent", userAgentFor(request.tag(RequestContext::class.java), snapshot))
                .build()
        }

        /**
         * The pure per-hop decision, factored out so tests can assert it for
         * `https` URLs (MockWebServer serves plain `http`, which the
         * HTTPS-only cookie rule correctly refuses) without a fake chain.
         */
        internal fun applyContext(
            request: Request,
            snapshot: RequestContext?,
            cookieSource: CookieSource?,
        ): Request {
            val hopUrl = request.url
            val tag = request.tag(RequestContext::class.java)
            val withUserAgent = applyUserAgent(request, snapshot)
            val builder = withUserAgent.newBuilder()

            if (tag != null) {
                val referer = tag.referer
                val chainOrigin = tag.origin
                val chainUrl = (tag.chainUrl ?: tag.pageUrl)?.toHttpUrlOrNull()
                val sameOrigin = chainUrl != null &&
                    chainUrl.scheme == hopUrl.scheme &&
                    chainUrl.host == hopUrl.host &&
                    chainUrl.port == hopUrl.port
                // D19a: the extractor set a Referer of its own and it must
                // win over the tag's referer. Keep it verbatim; the UA and
                // cookie rules below still apply (UA from the scoped
                // context only when the caller set none, cookies per hop).
                val preservedReferer = if (tag.preserveCallerReferer) request.header("Referer") else null
                if (preservedReferer != null) {
                    if (tag.sendOrigin && !sameOrigin && chainOrigin != null) {
                        builder.header("Origin", chainOrigin)
                    } else {
                        builder.removeHeader("Origin")
                    }
                } else if (referer != null && chainOrigin != null) {
                    builder.header("Referer", if (sameOrigin) referer else chainOrigin)
                    if (tag.sendOrigin && !sameOrigin) {
                        builder.header("Origin", chainOrigin)
                    } else {
                        builder.removeHeader("Origin")
                    }
                } else {
                    builder.removeHeader("Referer")
                    builder.removeHeader("Origin")
                }
            }

            if (!hopUrl.isHttps) {
                builder.removeHeader("Cookie")
            } else if (tag != null) {
                val cookie = mergedCookies(cookieSource, tag, hopUrl.toString())
                if (cookie.isNullOrBlank()) builder.removeHeader("Cookie") else builder.header("Cookie", cookie)
            } else if (withUserAgent.header("Cookie") == null) {
                val cookie = runCatching { cookieSource?.cookiesFor(hopUrl.toString()) }.getOrNull()
                if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
            }
            if (tag != null && tag.extraHeaders.isNotEmpty()) {
                // No known hosts (the sheet's own playlist fetch): nothing to restrict against, send them.
                val sameSite = tag.extraHeaderHosts.isEmpty() || tag.extraHeaderHosts.any { sameSite(it, hopUrl.host) }
                for ((name, value) in tag.extraHeaders) {
                    if (name.isBlank() || value.isBlank() || name.equals("Host", true) || name.equals("Accept-Encoding", true)) continue
                    if (name.equals("Cookie", true)) {
                        if (hopUrl.isHttps && tag.extraHeaderHosts.any { sameSite(it, hopUrl.host) }) builder.header("Cookie", mergeCookieHeaders(withUserAgent.header("Cookie"), value) ?: value)
                    } else if (sameSite || name.equals("Referer", true) || name.equals("Origin", true) || name.equals("User-Agent", true)) {
                        // Referer, Origin and User-Agent only say which page asked, so they always go (streams
                        // keep their segments on other hosts); any other extra header stays on its own site.
                        builder.header(name, value)
                    }
                }
            }
            return builder.build()
        }

        /** True when both hosts belong to the same site (same last two labels). */
        internal fun sameSite(a: String, b: String): Boolean {
            // Handles two-part endings such as co.uk, com.eg, org.au (no full public-suffix list).
            val second = setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go")
            fun key(h: String): String {
                val parts = h.lowercase().trimEnd('.').split('.')
                val take = if (parts.size >= 3 && parts.last().length == 2 && parts[parts.size - 2] in second) 3 else 2
                return parts.takeLast(take).joinToString(".")
            }
            return key(a) == key(b)
        }

        /**
         * The cookies for one hop: the WebView store's cookies for the hop
         * URL plus the cookies this download captured itself
         * ([ScopedCookieStore], D04), merged by cookie name with the
         * download's own capture winning a collision. HTTPS-only is
         * enforced by both sources and by the caller. Cookie values are
         * never logged or persisted; they only become this hop's header.
         */
        internal fun mergedCookies(
            cookieSource: CookieSource?,
            tag: RequestContext,
            hopUrl: String,
        ): String? {
            // A private-tab request never gets the normal profile's cookies.
            val webView = if (tag.incognito) null else runCatching { cookieSource?.cookiesFor(hopUrl) }.getOrNull()
            val scoped = runCatching { tag.scopedCookies?.cookiesFor(hopUrl) }.getOrNull()
            return mergeCookieHeaders(webView, scoped)
        }

        /** Merges two `Cookie` header values by name; [second] wins a name collision. */
        internal fun mergeCookieHeaders(first: String?, second: String?): String? {
            if (first.isNullOrBlank()) return second?.takeIf { it.isNotBlank() }
            if (second.isNullOrBlank()) return first
            val merged = LinkedHashMap<String, String>()
            for (header in listOf(first, second)) {
                for (pair in header.split(';')) {
                    val trimmed = pair.trim()
                    if (trimmed.isEmpty()) continue
                    val eq = trimmed.indexOf('=')
                    if (eq > 0) merged[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                    else merged[trimmed] = ""
                }
            }
            if (merged.isEmpty()) return null
            return merged.entries.joinToString("; ") { (name, value) -> "$name=$value" }
        }
    }
}
