package com.deeper.download.core

private val URL_REGEX = Regex("""https?://[^\s<>"'‎‏]+""", RegexOption.IGNORE_CASE)

/** Accepts only well-formed http(s) links. */
fun isValidLink(raw: String): Boolean {
    val text = raw.trim()
    if (text.contains(' ')) return false
    val lower = text.lowercase()
    if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return false
    val host = text.substringAfter("://").substringBefore('/').substringBefore('?')
    return host.contains('.') && host.length > 3
}

/**
 * Pulls the first http(s) link out of free text, such as the text another app shares.
 * Trailing punctuation that belongs to the sentence (not the link) is removed.
 */
fun extractFirstUrl(text: String): String? {
    val found = URL_REGEX.find(text)?.value ?: return null
    return cleanTrailingUrl(found).takeIf { isValidLink(it) }
}

/**
 * Pulls every http(s) link out of free text, in the order the links appear and without
 * duplicates. Each link gets the same trailing-punctuation cleanup as [extractFirstUrl],
 * and only links accepted by [isValidLink] are returned.
 */
fun extractAllUrls(text: String): List<String> =
    URL_REGEX.findAll(text)
        .map { cleanTrailingUrl(it.value) }
        .filter { isValidLink(it) }
        .distinct()
        .toList()

/** Removes trailing punctuation that belongs to the sentence, not the link. */
private fun cleanTrailingUrl(raw: String): String {
    var s = raw
    while (s.isNotEmpty()) {
        val strip = when (s.last()) {
            '.', ',', ';', ':', '!', '?', '،', '؛' -> true
            ')' -> s.count { it == ')' } > s.count { it == '(' }
            ']' -> s.count { it == ']' } > s.count { it == '[' }
            '}' -> s.count { it == '}' } > s.count { it == '{' }
            else -> false
        }
        if (!strip) break
        s = s.dropLast(1)
    }
    return s
}

private val MAGNET_REGEX = Regex("""magnet:\?[^\s<>"']+""", RegexOption.IGNORE_CASE)

/**
 * The first link another app would mean by sharing [text]: an http(s) URL or a
 * magnet link, whichever appears first. Used by the share-sheet intake, where
 * torrent apps share magnet links as plain text.
 */
fun extractSharedLink(text: String): String? {
    val url = URL_REGEX.find(text)?.let { match ->
        cleanTrailingUrl(match.value).takeIf { isValidLink(it) }?.let { match.range.first to it }
    }
    val magnet = MAGNET_REGEX.find(text)?.let { match ->
        match.range.first to cleanTrailingUrl(match.value)
    }
    return listOfNotNull(url, magnet).minByOrNull { it.first }?.second
}

/**
 * Every link in [text] — http(s) URLs and magnet links — in the order they
 * appear, without duplicates. URLs get the same cleanup and validation as
 * [extractAllUrls]; used where magnet links count too (batch import, link
 * files).
 */
fun extractAllSharedLinks(text: String): List<String> {
    val found = ArrayList<Pair<Int, String>>()
    URL_REGEX.findAll(text).forEach { match ->
        val cleaned = cleanTrailingUrl(match.value)
        if (isValidLink(cleaned)) found += match.range.first to cleaned
    }
    MAGNET_REGEX.findAll(text).forEach { match ->
        found += match.range.first to cleanTrailingUrl(match.value)
    }
    return found.sortedBy { it.first }.map { it.second }.distinct()
}

/** Turns a link found inside a document (possibly relative) into a full web address. */
fun resolveUrl(base: String, ref: String, inheritQuery: Boolean = false): String? {
    return try {
        resolveUrlUnsafe(base, ref, inheritQuery)
    } catch (e: Exception) {
        null
    }
}

private fun resolveUrlUnsafe(base: String, ref: String, inheritQuery: Boolean): String? {
    val baseUri = java.net.URI(base)
    val resolved = baseUri.resolve(ref.trim())
    val result = resolved.toString().takeIf { it.startsWith("http") } ?: return null
    if (!inheritQuery) return result
    // Playlist-scoped query inheritance (D01): a relative reference with
    // no query of its own inherits the parent playlist URL's query, so a
    // signed master URL keeps authorising its relative variants, segments
    // and keys. The child's own query always wins, params are never merged
    // or rebuilt, and nothing crosses hosts: absolute references (a scheme,
    // or a scheme-relative `//host` reference) never inherit.
    if (resolved.query != null) return result
    val baseQuery = baseUri.query ?: return result
    if (resolved.host != baseUri.host) return result
    val trimmed = ref.trim()
    if (trimmed.startsWith("//")) return result
    if (SCHEME_REGEX.containsMatchIn(trimmed)) return result
    val hash = result.indexOf('#')
    return if (hash >= 0) result.substring(0, hash) + "?$baseQuery" + result.substring(hash) else "$result?$baseQuery"
}

private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
