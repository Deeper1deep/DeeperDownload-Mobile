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

    private val ORIGIN = Regex("""^(https?)://([^/?#]+)""", RegexOption.IGNORE_CASE)
}
