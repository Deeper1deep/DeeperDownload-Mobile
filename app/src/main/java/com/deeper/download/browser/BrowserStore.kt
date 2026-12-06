package com.deeper.download.browser

import com.deeper.download.core.Bookmark
import com.deeper.download.core.BookmarkFolder
import com.deeper.download.core.BookmarkLibrary
import com.deeper.download.core.FolderBookmark
import com.deeper.download.core.HistoryEntry
import com.deeper.download.core.TabSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Keeps the browser's history and bookmarks on disk so they survive restarts,
 * in one small JSON file and with the same habits as `DownloadStore`:
 * entries that fail to parse are skipped, an unreadable file is renamed to
 * `.bad` instead of being overwritten, and saving goes through a temp file
 * that is renamed over the real one.
 */
class BrowserStore(private val file: File) {

    /** Serialises saves; see [save]. */
    private val saveLock = Any()
    private val saveCounter = AtomicLong(0)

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

    /**
     * The bookmark library (folders + foldered bookmarks), format version 2.
     * Files written by older versions have no "version" field and a flat
     * bookmarks array; those load with every bookmark at the root — that is
     * the migration, and the next save rewrites the file as version 2.
     */
    fun loadLibrary(): BookmarkLibrary {
        if (!file.exists()) return BookmarkLibrary()
        return try {
            val root = JSONObject(file.readText())
            val folders = root.optJSONArray("bookmarkFolders").toFolders()
            val folderIds = folders.map { it.id }.toSet()
            val bookmarks = root.optJSONArray("bookmarks").toFolderBookmarks(folderIds)
            BookmarkLibrary(folders, bookmarks)
        } catch (e: Exception) {
            BookmarkLibrary()
        }
    }

    /** The saved tab session (snapshots in order) and which of them was active; empty when none was saved. */
    fun loadTabs(): Pair<List<TabSnapshot>, Int> {
        if (!file.exists()) return emptyList<TabSnapshot>() to 0
        return try {
            val root = JSONObject(file.readText())
            val tabs = root.optJSONArray("tabs").toTabSnapshots()
            tabs to root.optInt("activeTab", 0).coerceIn(0, maxOf(0, tabs.size - 1))
        } catch (e: Exception) {
            emptyList<TabSnapshot>() to 0
        }
    }

    /**
     * Saves both lists. Safe to call from several threads at once: the writes
     * are serialised on a lock, and each save goes through its own uniquely
     * named temp file, so two overlapping saves can never interleave into a
     * torn file — the save that runs last wins, with a complete snapshot.
     */
    fun save(
        history: List<HistoryEntry>,
        bookmarks: List<Bookmark>,
        tabs: List<TabSnapshot> = emptyList(),
        activeTab: Int = 0,
        library: BookmarkLibrary? = null,
    ) {
        val root = JSONObject()
        val historyArray = JSONArray()
        history.forEach {
            historyArray.put(JSONObject().put("url", it.url).put("title", it.title).put("visitedAt", it.visitedAt))
        }
        val bookmarkArray = JSONArray()
        if (library != null) {
            // Version 2: bookmarks carry their folder and manual order, and
            // the folders are stored alongside.
            root.put("version", 2)
            val folderArray = JSONArray()
            library.folders.forEach {
                val o = JSONObject().put("id", it.id).put("name", it.name)
                if (it.parentId != null) o.put("parentId", it.parentId)
                folderArray.put(o)
            }
            root.put("bookmarkFolders", folderArray)
            library.bookmarks.forEach {
                val o = JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt).put("order", it.order)
                if (it.folderId != null) o.put("folderId", it.folderId)
                bookmarkArray.put(o)
            }
        } else {
            bookmarks.forEach {
                bookmarkArray.put(JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt))
            }
        }
        root.put("history", historyArray)
        root.put("bookmarks", bookmarkArray)
        val tabsArray = JSONArray()
        tabs.forEach {
            val o = JSONObject().put("url", it.url).put("title", it.title)
                .put("desktop", it.desktop).put("textZoom", it.textZoom)
            if (it.pinned) o.put("pinned", true)
            if (it.stateKey.isNotEmpty()) o.put("stateKey", it.stateKey)
            tabsArray.put(o)
        }
        root.put("tabs", tabsArray)
        root.put("activeTab", activeTab)
        synchronized(saveLock) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp-" + saveCounter.incrementAndGet())
            try {
                tmp.writeText(root.toString())
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            } finally {
                tmp.delete()
            }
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

    private fun JSONArray?.toFolders(): List<BookmarkFolder> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            runCatching {
                val o = getJSONObject(i)
                BookmarkFolder(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    parentId = o.optString("parentId").takeIf { it.isNotEmpty() },
                )
            }.getOrNull()
        }
    }

    private fun JSONArray?.toFolderBookmarks(folderIds: Set<String>): List<FolderBookmark> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            runCatching {
                val o = getJSONObject(i)
                FolderBookmark(
                    url = o.getString("url"),
                    title = o.optString("title"),
                    addedAt = o.getLong("addedAt"),
                    // Old files have no folderId: the bookmark sits at the root.
                    // A folderId pointing at a folder that no longer exists also lands at the root.
                    folderId = o.optString("folderId").takeIf { it.isNotEmpty() && it in folderIds },
                    order = o.optInt("order", i),
                )
            }.getOrNull()
        }
    }

    private fun JSONArray?.toTabSnapshots(): List<TabSnapshot> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            runCatching {
                val o = getJSONObject(i)
                TabSnapshot(
                    url = o.getString("url"),
                    title = o.optString("title"),
                    desktop = o.optBoolean("desktop"),
                    textZoom = o.optInt("textZoom", 100),
                    pinned = o.optBoolean("pinned"),
                    stateKey = o.optString("stateKey"),
                )
            }.getOrNull()
        }
    }
}
