package com.deeper.download.core

import java.net.URLEncoder

private const val DEFAULT_SEARCH_URL = "https://www.google.com/search?q="

/**
 * The search link used for text that is not an address; the browser sets it from the chosen search
 * engine (see [SearchEngine]). Defaults to Google so the pure rules below work without Android.
 */
@Volatile
var addressSearchBase: String = DEFAULT_SEARCH_URL

/**
 * Host-shaped text: dotted labels of letters/digits/hyphens (any script), `localhost`,
 * or an IPv4 address, with an optional port and an optional path/query/fragment.
 * The same pattern the browser's `UrlInput` uses.
 */
private val HOST_LIKE =
    Regex("""^([\p{L}\p{N}-]+(\.[\p{L}\p{N}-]+)+|localhost|\d{1,3}(\.\d{1,3}){3})(:\d+)?([/?#].*)?$""")

/**
 * Turns what the user typed in the browser address bar into a loadable URL.
 * Pure core version of the rules the browser already applies in `browser/UrlInput`:
 *
 * - A full http(s) link is kept exactly as typed (after trimming) — unless it
 *   contains whitespace, which no URL can, in which case it is treated as a search.
 * - A bare domain (`example.com`, `www.example.com/path`, `example.com:8080/x`,
 *   `localhost`, an IPv4 address) gets `https://` in front of it.
 * - Anything else — words, phrases with spaces, a single word with no dot —
 *   becomes a Google search for the typed text, URL-encoded.
 * - Blank input becomes an empty Google search URL. (Unlike `UrlInput.resolve`,
 *   which returns null for blank input, this function always returns a URL.)
 */
fun resolveAddressInput(input: String): String {
    val text = input.trim()
    if (text.isEmpty()) return addressSearchBase
    val lower = text.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
        return if (text.any { it.isWhitespace() }) searchUrl(text) else text
    }
    if (text.none { it.isWhitespace() } && HOST_LIKE.matches(text)) return "https://$text"
    return searchUrl(text)
}

private fun searchUrl(query: String): String = addressSearchBase + URLEncoder.encode(query, "UTF-8")
