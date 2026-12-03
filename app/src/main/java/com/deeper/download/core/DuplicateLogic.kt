package com.deeper.download.core

/**
 * Normalises a URL just enough that two spellings of the same address compare
 * equal, for spotting a download that is already in the list:
 *
 * - scheme and host are lower-cased (path and query keep their case — they can
 *   be case-sensitive on the server);
 * - the fragment (`#...`) is dropped — it never changes what is downloaded;
 * - a trailing slash on the path is dropped, including the root slash, so
 *   `https://a.com/` and `https://a.com` agree;
 * - a default port is dropped (`:80` for http, `:443` for https); any other
 *   port is kept;
 * - the query string is kept exactly as it is — signed links differ by query.
 *
 * Text without a `scheme://` part is returned trimmed, with any fragment
 * dropped; nothing else is promised about it.
 */
fun normalizeUrlForCompare(url: String): String {
    val noFragment = url.trim().substringBefore('#')
    val schemeSep = noFragment.indexOf("://")
    if (schemeSep < 0) return noFragment
    val scheme = noFragment.substring(0, schemeSep).lowercase()
    val rest = noFragment.substring(schemeSep + 3)

    // The authority ends at the first '/' or '?'.
    val authEnd = rest.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) rest.length else it }
    val authority = rest.substring(0, authEnd)
    val afterAuthority = rest.substring(authEnd)

    // Split off any userinfo, then host and port.
    val userinfo = if ('@' in authority) authority.substringBeforeLast('@') + "@" else ""
    val hostPort = authority.substringAfterLast('@')
    val host = hostPort.substringBefore(':').lowercase()
    val port = hostPort.substringAfter(':', "")
    val isDefaultPort = (scheme == "http" && port == "80") || (scheme == "https" && port == "443")
    val portPart = if (port.isEmpty() || isDefaultPort) "" else ":$port"

    // Path and query: drop a trailing slash from the path, keep the query untouched.
    val path = afterAuthority.substringBefore('?')
    val query = if ('?' in afterAuthority) "?" + afterAuthority.substringAfter('?') else ""
    val trimmedPath = if (path.length > 1 && path.endsWith('/')) path.dropLast(1) else path
    val finalPath = if (trimmedPath == "/") "" else trimmedPath

    return scheme + "://" + userinfo + host + portPart + finalPath + query
}

/** True when [url] — after [normalizeUrlForCompare] on both sides — is already among [existingUrls]. */
fun isDuplicateDownload(url: String, existingUrls: Collection<String>): Boolean {
    if (existingUrls.isEmpty()) return false
    val target = normalizeUrlForCompare(url)
    return existingUrls.any { normalizeUrlForCompare(it) == target }
}
