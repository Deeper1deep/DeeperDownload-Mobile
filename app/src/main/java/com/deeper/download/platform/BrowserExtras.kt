package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.DEFAULT_TRANSLATE_LANGUAGE
import com.deeper.download.core.ReaderPrefs
import com.deeper.download.core.SearchEngine
import com.deeper.download.core.addSearchTerm
import com.deeper.download.core.addressSearchBase
import com.deeper.download.core.parseSuggestions
import com.deeper.download.core.readerThemeById
import com.deeper.download.core.searchEngineById
import com.deeper.download.core.suggestUrlFor
import com.deeper.download.core.translateLanguageByCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class BrowserExtraSettings(
    val engine: SearchEngine,
    /** Ask the search engine for suggestions while typing (sends the typed text to it). Off by default. */
    val onlineSuggestions: Boolean,
    /** Offer a link found on the clipboard when the address bar is opened. Off by default. */
    val clipboardSuggest: Boolean,
    val translateLang: String,
    val reader: ReaderPrefs,
)

/**
 * The browser's own small preference store (search engine, address bar helpers, reader look, translation
 * language) and the typed-search history. Kept apart from [SettingsRepository] so the two do not depend
 * on each other. The chosen engine is pushed into the address rules (`addressSearchBase`) as soon as it is read.
 */
class BrowserExtras private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("browser_extras", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<BrowserExtraSettings> = state.asStateFlow()

    private val searches = MutableStateFlow(readSearches())
    val searchHistory: StateFlow<List<String>> = searches.asStateFlow()

    init {
        addressSearchBase = state.value.engine.searchBase
    }

    private fun read() = BrowserExtraSettings(
        engine = searchEngineById(prefs.getString(K_ENGINE, null)),
        onlineSuggestions = prefs.getBoolean(K_ONLINE, false),
        clipboardSuggest = prefs.getBoolean(K_CLIPBOARD, false),
        translateLang = translateLanguageByCode(prefs.getString(K_LANG, DEFAULT_TRANSLATE_LANGUAGE)).code,
        reader = ReaderPrefs(
            fontPercent = prefs.getInt(K_R_FONT, 100),
            lineSpacing = prefs.getFloat(K_R_SPACING, 1.6f),
            theme = readerThemeById(prefs.getString(K_R_THEME, null)),
            serif = prefs.getBoolean(K_R_SERIF, false),
        ).clamped(),
    )

    fun update(transform: (BrowserExtraSettings) -> BrowserExtraSettings) {
        val next = transform(state.value).let { it.copy(reader = it.reader.clamped(), translateLang = translateLanguageByCode(it.translateLang).code) }
        prefs.edit()
            .putString(K_ENGINE, next.engine.id)
            .putBoolean(K_ONLINE, next.onlineSuggestions)
            .putBoolean(K_CLIPBOARD, next.clipboardSuggest)
            .putString(K_LANG, next.translateLang)
            .putInt(K_R_FONT, next.reader.fontPercent)
            .putFloat(K_R_SPACING, next.reader.lineSpacing)
            .putString(K_R_THEME, next.reader.theme.id)
            .putBoolean(K_R_SERIF, next.reader.serif)
            .apply()
        state.value = next
        addressSearchBase = next.engine.searchBase
    }

    private fun readSearches(): List<String> = runCatching {
        val arr = JSONArray(prefs.getString(K_SEARCHES, "[]"))
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    /** Remembers what the user searched for (never called for private tabs). */
    fun recordSearch(term: String) {
        val next = addSearchTerm(searches.value, term)
        if (next == searches.value) return
        searches.value = next
        prefs.edit().putString(K_SEARCHES, JSONArray(next).toString()).apply()
    }

    fun clearSearchHistory() {
        searches.value = emptyList()
        prefs.edit().remove(K_SEARCHES).apply()
    }

    /** The engine's own suggestions for [query]; empty when the engine has none or the request fails. Network thread work. */
    suspend fun fetchOnlineSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val url = suggestUrlFor(state.value.engine, query) ?: return@withContext emptyList()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != 200) return@withContext emptyList()
            val body = conn.inputStream.use { it.readNBytesCapped(MAX_SUGGEST_BYTES) }
            parseSuggestions(String(body, Charsets.UTF_8))
        } catch (e: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCapped(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(2048)
        while (out.size() < max) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_SUGGEST_BYTES = 16 * 1024
        private const val K_ENGINE = "engine"
        private const val K_ONLINE = "online_suggestions"
        private const val K_CLIPBOARD = "clipboard_suggest"
        private const val K_LANG = "translate_lang"
        private const val K_R_FONT = "reader_font"
        private const val K_R_SPACING = "reader_spacing"
        private const val K_R_THEME = "reader_theme"
        private const val K_R_SERIF = "reader_serif"
        private const val K_SEARCHES = "search_history"

        @Volatile private var instance: BrowserExtras? = null

        fun get(context: Context): BrowserExtras =
            instance ?: synchronized(this) { instance ?: BrowserExtras(context.applicationContext).also { instance = it } }
    }
}
