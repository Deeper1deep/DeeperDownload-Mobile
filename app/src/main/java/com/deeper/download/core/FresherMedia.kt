package com.deeper.download.core

/**
 * Stream and file addresses captured from a page often carry a short-lived signed token (usually in the
 * query: `?token=...&expires=...`). When such an address stops working, the page itself usually offers a
 * newly signed address for the same media.
 *
 * Returns the address in [candidates] that is the same media as [staleUrl] but with different
 * signing — same scheme-less host (case-insensitive) and same path, different query — or null when there
 * is none. If [staleUrl] is itself still offered, nothing is fresher, so the answer is null. When several
 * qualify, the last one wins (the page lists newer requests later). Matching on the path only, never just
 * the file name, so two different videos that are both called `master.m3u8` are never mixed up.
 */
fun findFresherUrl(staleUrl: String, candidates: List<String>): String? {
    if (candidates.contains(staleUrl)) return null
    val key = mediaKey(staleUrl) ?: return null
    return candidates.lastOrNull { it != staleUrl && mediaKey(it) == key }
}

/** `host/path` of an http(s) address, without scheme, query and fragment; null for anything else. */
internal fun mediaKey(url: String): String? {
    val match = KEY.find(url.trim()) ?: return null
    val host = match.groupValues[2].substringAfterLast('@').lowercase()
    if (host.isEmpty()) return null
    return host + match.groupValues[3]
}

private val KEY = Regex("""^(https?)://([^/?#]+)([^?#]*)""", RegexOption.IGNORE_CASE)
