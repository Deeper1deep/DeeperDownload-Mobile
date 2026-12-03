package com.deeper.download.browser

import java.net.URLEncoder

/** Turns what the user typed in the address bar into something a web view can load. */
object UrlInput {
    const val SEARCH_URL = "https://www.google.com/search?q="
    const val HOME_URL = "https://www.google.com/"

    private val HOST_LIKE = Regex("""^([\p{L}\p{N}-]+(\.[\p{L}\p{N}-]+)+|localhost|\d{1,3}(\.\d{1,3}){3})(:\d+)?([/?#].*)?$""")

    fun resolve(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return if (text.any { it.isWhitespace() }) search(text) else text
        }
        if (text.none { it.isWhitespace() } && HOST_LIKE.matches(text)) return "https://$text"
        return search(text)
    }

    private fun search(query: String) = SEARCH_URL + URLEncoder.encode(query, "UTF-8")

    /** The part of a link people recognise: the host without "www.". */
    fun displayHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val afterScheme = url.substringAfter("://", url)
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':')
        return host.removePrefix("www.")
    }

    /** Host of a link, lower case, or null when there is none. */
    fun hostOf(url: String?): String? {
        val h = displayHostRaw(url)
        return h.takeIf { it.isNotEmpty() }
    }

    private fun displayHostRaw(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return ""
        return afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase()
    }
}
