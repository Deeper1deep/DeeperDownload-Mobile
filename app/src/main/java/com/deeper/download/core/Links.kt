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

/** Turns a link found inside a document (possibly relative) into a full web address. */
fun resolveUrl(base: String, ref: String): String? = try {
    java.net.URI(base).resolve(ref.trim()).toString().takeIf { it.startsWith("http") }
} catch (e: Exception) {
    null
}
