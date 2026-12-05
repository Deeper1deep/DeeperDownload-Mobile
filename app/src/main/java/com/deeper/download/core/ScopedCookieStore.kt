package com.deeper.download.core

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The cookies one download captured for itself from `Set-Cookie`
 * responses (D04). One instance per download: the downloader creates it
 * when a download starts, attaches it to the download's [RequestContext],
 * and every sub-request of that download carries it as a tag, so the
 * interceptor can consult it for that chain only.
 *
 * This store is deliberately **not** the WebView store and is never
 * written back into it: a cookie a CDN sets on a playlist response may
 * belong to a host the WebView never visited, and a download's session
 * must never leak into the browser or into another download. It is
 * in-memory only, dies with the download, and is consulted HTTPS-only
 * (see [cookiesFor]) with the same scoping rules `CookieManager`
 * applies: domain, path, expiry, and `Secure`.
 *
 * Cookie values are never logged, persisted, or shown anywhere: they
 * only flow from [storeFrom] into a `Cookie` header built by
 * [cookiesFor] for the matching URL.
 */
class ScopedCookieStore {

    private data class Cookie(
        val name: String,
        val value: String,
        val domain: String,
        val hostOnly: Boolean,
        val path: String,
        val secure: Boolean,
        val expiresAtMs: Long?,
    )

    private val cookies = ArrayList<Cookie>()

    /** Records the `Set-Cookie` headers of the response fetched from [responseUrl]. */
    @Synchronized
    fun storeFrom(responseUrl: String, setCookieHeaders: List<String>) {
        val url = runCatching { java.net.URI(responseUrl) }.getOrNull() ?: return
        val host = url.host?.lowercase() ?: return
        val defaultPath = defaultPath(url.rawPath)
        val now = System.currentTimeMillis()
        for (header in setCookieHeaders) {
            parse(header, host, defaultPath, now)?.let { parsed ->
                cookies.removeAll { it.name == parsed.name && it.domain == parsed.domain && it.path == parsed.path }
                if (parsed.expiresAtMs == null || parsed.expiresAtMs > now) cookies += parsed
            } ?: run {
                // An expired or Max-Age=0 cookie deletes the stored one.
                val name = header.substringBefore(';').substringBefore('=').trim()
                if (name.isNotEmpty()) cookies.removeAll { it.name == name }
            }
        }
    }

    /**
     * The `Cookie` header value for [url], or null when no stored cookie
     * matches. Only ever returns a value for `https` URLs: a cookie
     * captured over HTTPS must never be sent over cleartext, and a
     * `Secure` cookie is additionally restricted to HTTPS (which, given
     * this rule, is every URL that reaches here).
     */
    @Synchronized
    fun cookiesFor(url: String): String? {
        val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        if (parsed.scheme?.lowercase() != "https") return null
        val host = parsed.host?.lowercase() ?: return null
        val path = parsed.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAtMs != null && it.expiresAtMs <= now }
        val matching = cookies.filter { matches(it, host, path) }
        if (matching.isEmpty()) return null
        return matching.joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized
    fun isEmpty(): Boolean = cookies.isEmpty()

    private fun matches(cookie: Cookie, host: String, path: String): Boolean {
        val hostOk = if (cookie.hostOnly) host == cookie.domain else host == cookie.domain || host.endsWith(".${cookie.domain}")
        if (!hostOk) return false
        if (!path.startsWith(cookie.path)) return false
        return true
    }

    private fun defaultPath(rawPath: String?): String {
        if (rawPath.isNullOrEmpty() || !rawPath.startsWith("/")) return "/"
        val lastSlash = rawPath.lastIndexOf('/')
        return if (lastSlash <= 0) "/" else rawPath.substring(0, lastSlash)
    }

    private fun parse(header: String, responseHost: String, defaultPath: String, now: Long): Cookie? {
        val parts = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val nameValue = parts.first()
        val eq = nameValue.indexOf('=')
        if (eq <= 0) return null
        val name = nameValue.substring(0, eq).trim()
        val value = nameValue.substring(eq + 1).trim()
        if (name.isEmpty()) return null
        var domain: String? = null
        var hostOnly = true
        var path: String? = null
        var secure = false
        var expiresAtMs: Long? = null
        for (attr in parts.drop(1)) {
            val attrEq = attr.indexOf('=')
            val attrName = (if (attrEq >= 0) attr.substring(0, attrEq) else attr).trim().lowercase()
            val attrValue = if (attrEq >= 0) attr.substring(attrEq + 1).trim() else ""
            when (attrName) {
                "domain" -> {
                    val d = attrValue.trimStart('.').lowercase()
                    if (d.isNotEmpty()) {
                        domain = d
                        hostOnly = false
                    }
                }
                "path" -> if (attrValue.startsWith("/")) path = attrValue
                "secure" -> secure = true
                "max-age" -> {
                    val seconds = attrValue.toLongOrNull()
                    if (seconds != null) expiresAtMs = now + seconds * 1000
                }
                "expires" -> if (expiresAtMs == null) expiresAtMs = parseHttpDate(attrValue)
            }
        }
        return Cookie(
            name = name,
            value = value,
            domain = domain ?: responseHost,
            hostOnly = hostOnly,
            path = path ?: defaultPath,
            secure = secure,
            expiresAtMs = expiresAtMs,
        )
    }

    private fun parseHttpDate(value: String): Long? {
        val formats = listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd-MMM-yyyy HH:mm:ss zzz")
        for (format in formats) {
            val parsed = runCatching {
                SimpleDateFormat(format, Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }.parse(value)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return null
    }
}
