package com.deeper.download.core

import java.net.URLEncoder

/** How an engine's online suggestion endpoint answers. */
enum class SuggestFormat { OPEN_SEARCH, DUCKDUCKGO }

/**
 * A search engine the address bar can use. [searchBase] is the link up to and including `q=`;
 * [suggestBase] is the engine's own suggestion endpoint (also ending in the query parameter), or null
 * when the engine has none the browser uses.
 */
enum class SearchEngine(
    val id: String,
    val label: String,
    val searchBase: String,
    val suggestBase: String?,
    val suggestFormat: SuggestFormat = SuggestFormat.OPEN_SEARCH,
) {
    GOOGLE("google", "Google", "https://www.google.com/search?q=", "https://suggestqueries.google.com/complete/search?client=firefox&q="),
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com/ac/?type=list&q=", SuggestFormat.OPEN_SEARCH),
    BING("bing", "Bing", "https://www.bing.com/search?q=", "https://api.bing.com/osjson.aspx?query="),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=", "https://search.brave.com/api/suggest?q="),
    ECOSIA("ecosia", "Ecosia", "https://www.ecosia.org/search?q=", null),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/do/search?q=", null),
}

val DEFAULT_SEARCH_ENGINE = SearchEngine.GOOGLE

/** The engine with this stored id, or the default for an unknown or empty id. */
fun searchEngineById(id: String?): SearchEngine = SearchEngine.entries.firstOrNull { it.id == id } ?: DEFAULT_SEARCH_ENGINE

fun searchUrlFor(engine: SearchEngine, query: String): String = engine.searchBase + URLEncoder.encode(query, "UTF-8")

/** The online-suggestions request for [query], or null when the engine has no endpoint or the query is blank. */
fun suggestUrlFor(engine: SearchEngine, query: String): String? {
    val base = engine.suggestBase ?: return null
    val q = query.trim()
    if (q.isEmpty()) return null
    return base + URLEncoder.encode(q, "UTF-8")
}

/**
 * Reads an OpenSearch-style answer (`["query",["a","b",...]]`) into its suggestion strings.
 * Anything that is not in that shape gives an empty list, never an exception.
 */
fun parseSuggestions(body: String, limit: Int = 6): List<String> {
    return try {
        val root = org.json.JSONArray(body)
        val list = root.optJSONArray(1) ?: return emptyList()
        (0 until list.length()).mapNotNull { i ->
            // DuckDuckGo's "list" answer has plain strings too; objects carry "phrase".
            val item = list.opt(i)
            when (item) {
                is String -> item
                is org.json.JSONObject -> item.optString("phrase")
                else -> null
            }?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct().take(limit)
    } catch (e: Exception) {
        emptyList()
    }
}
