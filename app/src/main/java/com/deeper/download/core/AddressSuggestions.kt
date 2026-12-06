package com.deeper.download.core

enum class SuggestionKind { CLIPBOARD, BOOKMARK, VISITED, SEARCH_HISTORY, ONLINE }

/** One row under the address bar. [url] is set for pages (open it); null means "search for [text]". */
data class AddressSuggestion(val kind: SuggestionKind, val text: String, val title: String = "", val url: String? = null)

private fun host(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase().removePrefix("www.")

private fun matches(tokens: List<String>, vararg fields: String): Boolean {
    val hay = fields.joinToString("\n").lowercase()
    return tokens.all { hay.contains(it) }
}

/** The first web link in [text] when it is the only thing there, e.g. a copied address; else null. */
fun clipboardUrl(text: String?): String? {
    val t = text?.trim().orEmpty()
    if (t.isEmpty() || t.length > 2000 || t.any { it.isWhitespace() }) return null
    val lower = t.lowercase()
    if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return null
    val h = host(t)
    return t.takeIf { h.isNotEmpty() && h.any { ch -> ch == '.' } || h == "localhost" }
}

/**
 * What to list under the address bar for what has been typed so far.
 *
 * - Empty text: the copied link (when the user allowed that and one is on the clipboard), then recent searches.
 * - Otherwise: bookmarks, then visited pages (newest first), then earlier searches that match, then online
 *   suggestions. A page appears once, and a bookmarked page is not repeated as a visit.
 * Every token the user typed must appear in the title or address (any case).
 */
fun addressSuggestions(
    query: String,
    history: List<HistoryEntry>,
    bookmarks: List<Bookmark>,
    searchHistory: List<String>,
    clipboard: String? = null,
    online: List<String> = emptyList(),
    limit: Int = 8,
): List<AddressSuggestion> {
    val q = query.trim()
    val out = ArrayList<AddressSuggestion>()
    if (q.isEmpty()) {
        clipboardUrl(clipboard)?.let { out += AddressSuggestion(SuggestionKind.CLIPBOARD, it, url = it) }
        searchHistory.take(limit).forEach { out += AddressSuggestion(SuggestionKind.SEARCH_HISTORY, it) }
        return out.take(limit)
    }
    val tokens = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val seen = HashSet<String>()
    // Pages whose address starts with what was typed come first within each group.
    fun rank(url: String): Int = if (host(url).startsWith(tokens.first())) 0 else 1
    bookmarks.filter { matches(tokens, it.title, it.url) }.sortedBy { rank(it.url) }.forEach {
        if (seen.add(it.url)) out += AddressSuggestion(SuggestionKind.BOOKMARK, it.title.ifBlank { it.url }, it.title, it.url)
    }
    history.filter { matches(tokens, it.title, it.url) }.sortedBy { rank(it.url) }.forEach {
        if (seen.add(it.url)) out += AddressSuggestion(SuggestionKind.VISITED, it.title.ifBlank { it.url }, it.title, it.url)
    }
    val lowerQ = q.lowercase()
    searchHistory.filter { it.lowercase().contains(lowerQ) && !it.equals(q, true) }.forEach {
        out += AddressSuggestion(SuggestionKind.SEARCH_HISTORY, it)
    }
    online.filter { !it.equals(q, true) }.forEach {
        if (out.none { s -> s.url == null && s.text.equals(it, true) }) out += AddressSuggestion(SuggestionKind.ONLINE, it)
    }
    return out.take(limit)
}

const val MAX_SEARCH_HISTORY = 100

/** Puts [term] at the top (moving it up when already there), capped; blank terms are ignored. */
fun addSearchTerm(list: List<String>, term: String): List<String> {
    val t = term.trim()
    if (t.isEmpty()) return list
    return (listOf(t) + list.filterNot { it.equals(t, true) }).take(MAX_SEARCH_HISTORY)
}

/** True when the address bar would send [input] to a search engine rather than load it as an address. */
fun isSearchInput(input: String): Boolean {
    val t = input.trim()
    if (t.isEmpty()) return false
    val resolved = resolveAddressInput(t)
    return resolved.startsWith(addressSearchBase) && resolved != t
}
