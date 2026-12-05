package com.deeper.download.core

/**
 * The headers a browser would send when a page asks for a media file: where it came from (Referer),
 * the site that asks (Origin) and the browser's own name (User-Agent). Signed or hot-link-protected hosts
 * answer 403 when these are missing.
 *
 * Cookies are deliberately not here. The app's HTTP client adds the browser's cookies for each address it
 * requests, redirects included, and only to that address. A Cookie header copied from the page address
 * would also travel to other hosts (segment servers, redirect targets).
 */
object RequestHeaders {

    /** `https://host[:port]` of an address, or null when it is not an http(s) address. */
    fun originOf(url: String?): String? {
        if (url == null) return null
        val match = ORIGIN.find(url.trim()) ?: return null
        val scheme = match.groupValues[1].lowercase()
        val authority = match.groupValues[2].substringAfterLast('@')
        if (authority.isEmpty()) return null
        return "$scheme://$authority"
    }

    fun build(pageUrl: String?, userAgent: String? = null): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val origin = originOf(pageUrl)
        if (pageUrl != null && origin != null) {
            headers["Referer"] = pageUrl.trim().substringBefore('#')
            headers["Origin"] = origin
        }
        if (!userAgent.isNullOrBlank()) headers["User-Agent"] = userAgent
        return headers
    }

    /**
     * The headers for one non-OkHttp fetch of [targetUrl] (the preview player, a thumbnail): the
     * interceptor's per-hop policy, applied once for this hop (D22). Same-origin hop: the full
     * chain URL as Referer and no Origin. Cross-origin hop: the chain origin only as Referer, and
     * Origin only when [sendOrigin] allows it. No Cookie is ever included: the preview player and
     * the thumbnail fetcher cannot carry the browser's cookies, and a frozen cookie from the page
     * URL must never leak onto another host. [build] is unchanged: it keeps the old blanket
     * behaviour for its remaining call sites.
     */
    fun previewHeaders(
        pageUrl: String?,
        userAgent: String? = null,
        targetUrl: String,
        sendOrigin: Boolean = true,
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val chain = pageUrl?.trim()?.substringBefore('#')?.takeIf { it.isNotEmpty() }
        val chainOrigin = originOf(chain)
        if (chain != null && chainOrigin != null) {
            val sameOrigin = chain.toHttpUrlOrNullCompat()?.let { it == targetUrl.toHttpUrlOrNullCompat() } ?: false
            if (sameOrigin) {
                headers["Referer"] = chain
            } else {
                headers["Referer"] = chainOrigin
                if (sendOrigin) headers["Origin"] = chainOrigin
            }
        }
        if (!userAgent.isNullOrBlank()) headers["User-Agent"] = userAgent
        return headers
    }

    private fun defaultPort(origin: String): Int = if (origin.startsWith("https:", ignoreCase = true)) 443 else 80

    /** Parses [url] into scheme/host/port without OkHttp (this file is pure core). Null when unparseable. */
    private data class ParsedUrl(val scheme: String, val host: String, val port: Int)

    private fun String.toHttpUrlOrNullCompat(): ParsedUrl? {
        val match = Regex("""^(https?)://([^/?#:]+)(?::(\d+))?""", RegexOption.IGNORE_CASE).find(trim()) ?: return null
        val scheme = match.groupValues[1].lowercase()
        val host = match.groupValues[2].substringAfterLast('@').lowercase()
        val port = match.groupValues[3].toIntOrNull() ?: defaultPort("$scheme://$host")
        return ParsedUrl(scheme, host, port)
    }

    /**
     * Reads at most [maxBytes] from [input], returning null (without allocating the excess) when the
     * stream holds more (D21): an oversized thumbnail body aborts at the cap instead of being read
     * whole into memory first. Returns the bytes read, which may be empty.
     */
    internal fun readAtMost(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private val ORIGIN = Regex("""^(https?)://([^/?#]+)""", RegexOption.IGNORE_CASE)
}
