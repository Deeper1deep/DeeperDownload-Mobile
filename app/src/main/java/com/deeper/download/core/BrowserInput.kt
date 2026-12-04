package com.deeper.download.core

import java.net.URLEncoder

/** Turns what the user typed in the address bar into a URL to open. */
object BrowserInput {
    const val SEARCH_URL = "https://duckduckgo.com/?q="

    fun resolve(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return text
        if (lower.startsWith("magnet:")) return text
        val looksLikeHost = !text.contains(' ') && text.substringBefore('/').contains('.') &&
            !text.substringBefore('/').endsWith('.') && !text.startsWith('.')
        return if (looksLikeHost) "https://$text" else SEARCH_URL + URLEncoder.encode(text, "UTF-8")
    }

    fun hostOf(url: String): String? {
        if (!(url.startsWith("http://", true) || url.startsWith("https://", true))) return null
        val authority = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').substringBefore(':').lowercase().takeIf { it.isNotEmpty() }
    }
}
