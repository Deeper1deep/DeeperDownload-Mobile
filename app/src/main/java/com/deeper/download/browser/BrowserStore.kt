package com.deeper.download.browser

import com.deeper.download.core.Bookmark
import com.deeper.download.core.HistoryEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps the browser's history and bookmarks on disk so they survive restarts,
 * in one small JSON file and with the same habits as `DownloadStore`:
 * entries that fail to parse are skipped, an unreadable file is renamed to
 * `.bad` instead of being overwritten, and saving goes through a temp file
 * that is renamed over the real one.
 */
class BrowserStore(private val file: File) {

    /** The stored history (newest first) and bookmarks (newest first); empty when nothing is stored. */
    fun load(): Pair<List<HistoryEntry>, List<Bookmark>> {
        if (!file.exists()) return emptyList<HistoryEntry>() to emptyList()
        return try {
            val root = JSONObject(file.readText())
            val history = root.optJSONArray("history").toHistory()
            val bookmarks = root.optJSONArray("bookmarks").toBookmarks()
            history to bookmarks
        } catch (e: Exception) {
            runCatching { file.renameTo(File(file.path + ".bad")) }
            emptyList<HistoryEntry>() to emptyList()
        }
    }

    fun save(history: List<HistoryEntry>, bookmarks: List<Bookmark>) {
        val root = JSONObject()
        val historyArray = JSONArray()
        history.forEach {
            historyArray.put(JSONObject().put("url", it.url).put("title", it.title).put("visitedAt", it.visitedAt))
        }
        val bookmarkArray = JSONArray()
        bookmarks.forEach {
            bookmarkArray.put(JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt))
        }
        root.put("history", historyArray)
        root.put("bookmarks", bookmarkArray)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun JSONArray?.toHistory(): List<HistoryEntry> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            runCatching {
                val o = getJSONObject(i)
                HistoryEntry(o.getString("url"), o.optString("title"), o.getLong("visitedAt"))
            }.getOrNull()
        }
    }

    private fun JSONArray?.toBookmarks(): List<Bookmark> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            runCatching {
                val o = getJSONObject(i)
                Bookmark(o.getString("url"), o.optString("title"), o.getLong("addedAt"))
            }.getOrNull()
        }
    }
}
