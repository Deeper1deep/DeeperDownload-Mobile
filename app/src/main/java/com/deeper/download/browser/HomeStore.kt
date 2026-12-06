package com.deeper.download.browser

import com.deeper.download.core.ReadingItem
import com.deeper.download.core.Shortcut
import com.deeper.download.core.defaultShortcuts
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HomeData(val shortcuts: List<Shortcut>, val reading: List<ReadingItem>)

/**
 * Home-screen shortcuts and the reading list, in their own file so the history and bookmark file
 * keeps its format. A missing file gives the default shortcuts; an unreadable one is kept as `.bad`.
 */
class HomeStore(private val file: File) {
    fun load(): HomeData {
        if (!file.exists()) return HomeData(defaultShortcuts(), emptyList())
        return try {
            val root = JSONObject(file.readText())
            HomeData(
                root.getJSONArray("shortcuts").objects { Shortcut(it.getString("id"), it.getString("title"), it.getString("url")) },
                root.getJSONArray("reading").objects {
                    ReadingItem(it.getString("url"), it.getString("title"), it.getLong("addedAt"), it.optBoolean("read"))
                },
            )
        } catch (e: Exception) {
            file.renameTo(File(file.path + ".bad"))
            HomeData(defaultShortcuts(), emptyList())
        }
    }

    @Synchronized
    fun save(data: HomeData) {
        val shortcuts = JSONArray()
        data.shortcuts.forEach { shortcuts.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url)) }
        val reading = JSONArray()
        data.reading.forEach {
            reading.put(JSONObject().put("url", it.url).put("title", it.title).put("addedAt", it.addedAt).put("read", it.read))
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("shortcuts", shortcuts).put("reading", reading).toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> =
        (0 until length()).mapNotNull { i -> runCatching { read(getJSONObject(i)) }.getOrNull() }
}
