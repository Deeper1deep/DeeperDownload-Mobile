package com.deeper.download.engine

import com.deeper.download.core.FileCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keeps the download list on disk so it survives restarts. Live values (speed) are not saved. */
class DownloadStore(private val file: File) {

    /** True when the last [load] could not read the whole list, so some entries may be missing. */
    var loadWasDamaged = false
        private set

    fun load(): List<DownloadItem> {
        loadWasDamaged = false
        if (!file.exists()) return emptyList()
        val text = runCatching { file.readText() }.getOrNull() ?: run {
            loadWasDamaged = true
            return emptyList()
        }
        // The common case: the whole array parses (a single bad entry is
        // skipped, as before).
        runCatching { parseArray(text) }.getOrNull()?.let { return it }
        loadWasDamaged = true
        // One corrupt file must not lose the whole list (D39): keep the
        // unreadable file for inspection, fall back to the previous good
        // copy, and salvage individual entries from the corrupt text as
        // a last resort.
        runCatching { file.renameTo(File(file.path + ".bad")) }
        val bak = File(file.path + ".bak")
        if (bak.exists()) {
            runCatching { parseArray(bak.readText()) }.getOrNull()?.let { return it }
        }
        return salvage(text)
    }

    private fun parseArray(text: String): List<DownloadItem> {
        val arr = JSONArray(text)
        val items = (0 until arr.length()).mapNotNull { i -> runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull() }
        if (items.size != arr.length()) loadWasDamaged = true
        return items
    }

    /**
     * Recovers the entries that are still intact JSON objects from text
     * whose array structure is broken (a truncated write, a bad byte).
     * Scans for balanced top-level objects, tolerating strings and
     * escapes; an object that does not parse as a download is skipped.
     */
    private fun salvage(text: String): List<DownloadItem> {
        val found = ArrayList<DownloadItem>()
        var i = 0
        while (i < text.length) {
            if (text[i] != '{') {
                i++
                continue
            }
            var depth = 0
            var inString = false
            var escaped = false
            var j = i
            while (j < text.length) {
                val ch = text[j]
                if (inString) {
                    if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') inString = false
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) break
                        }
                    }
                }
                j++
            }
            if (depth != 0) break
            runCatching { fromJson(JSONObject(text.substring(i, j + 1))) }.getOrNull()?.let { found += it }
            i = j + 1
        }
        return found
    }

    fun save(items: List<DownloadItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
        // Keep the previous good copy before replacing the file, so a
        // corrupt write can fall back to it on the next load. Only a
        // file that still parses counts as good: a corrupt current file
        // must never overwrite a good backup.
        if (file.exists()) {
            runCatching {
                JSONArray(file.readText())
                file.copyTo(File(file.path + ".bak"), overwrite = true)
            }
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun toJson(i: DownloadItem): JSONObject {
        val o = JSONObject()
            .put("id", i.id)
            .put("url", i.url)
            .put("fileName", i.fileName)
            .put("category", i.category.name)
            .put("totalBytes", i.totalBytes)
            .put("downloadedBytes", i.downloadedBytes)
            .put("status", i.status.name)
            .put("connections", i.connections)
            .put("speedLimitBps", i.speedLimitBps)
            .put("createdAt", i.createdAt)
            .put("isStream", i.isStream)
            .put("isPrivate", i.isPrivate)
            .put("resolveLater", i.resolveLater)
            .put("toMp3", i.toMp3)
            .put("trimStartMs", i.trimStartMs)
            .put("trimEndMs", i.trimEndMs)
        i.mimeType?.let { o.put("mimeType", it) }
        i.errorCode?.let { o.put("errorCode", it) }
        i.validator?.let { o.put("validator", it) }
        i.resumable?.let { o.put("resumable", it) }
        i.referer?.let { o.put("referer", it) }
        i.audioUrl?.let { o.put("audioUrl", it) }
        // Cookie and Authorization are secrets: they are never written to disk (kept in memory only).
        val savedHeaders = i.headers.filterKeys { !it.equals("Cookie", true) && !it.equals("Authorization", true) && !it.equals("Proxy-Authorization", true) }
        if (savedHeaders.isNotEmpty()) o.put("headers", JSONObject().also { h -> savedHeaders.forEach { (k, v) -> h.put(k, v) } })
        i.targetRef?.let { o.put("targetRef", it) }
        i.savedUri?.let { o.put("savedUri", it) }
        i.savedPath?.let { o.put("savedPath", it) }
        i.audioFileName?.let { o.put("audioFileName", it) }
        i.mergeContainer?.let { o.put("mergeContainer", it) }
        i.sourceKey?.let { o.put("sourceKey", it) }
        i.sourcePage?.let { o.put("sourcePage", it) }
        val events = JSONArray()
        i.events.forEach { e ->
            val eo = JSONObject().put("t", e.time).put("c", e.code)
            e.arg?.let { eo.put("a", it) }
            events.put(eo)
        }
        o.put("events", events)
        return o
    }

    private fun fromJson(o: JSONObject): DownloadItem {
        val events = o.optJSONArray("events")?.let { arr ->
            (0 until arr.length()).map { n ->
                val eo = arr.getJSONObject(n)
                DownloadEvent(eo.getLong("t"), eo.getString("c"), eo.optString("a").takeIf { it.isNotEmpty() })
            }
        } ?: emptyList()
        return DownloadItem(
            id = o.getLong("id"),
            url = o.getString("url"),
            fileName = o.getString("fileName"),
            mimeType = o.optString("mimeType").takeIf { it.isNotEmpty() },
            category = runCatching { FileCategory.valueOf(o.getString("category")) }.getOrDefault(FileCategory.OTHER),
            totalBytes = o.getLong("totalBytes"),
            downloadedBytes = o.getLong("downloadedBytes"),
            status = runCatching { DownloadStatus.valueOf(o.getString("status")) }.getOrDefault(DownloadStatus.PAUSED),
            errorCode = o.optString("errorCode").takeIf { it.isNotEmpty() },
            validator = o.optString("validator").takeIf { it.isNotEmpty() },
            resumable = if (o.has("resumable")) o.getBoolean("resumable") else null,
            connections = o.optInt("connections", 16),
            speedLimitBps = o.optLong("speedLimitBps", 0),
            createdAt = o.getLong("createdAt"),
            isStream = o.optBoolean("isStream", false),
            isPrivate = o.optBoolean("isPrivate", false),
            audioUrl = o.optString("audioUrl").takeIf { it.isNotEmpty() },
            resolveLater = o.optBoolean("resolveLater", false),
            toMp3 = o.optBoolean("toMp3", false),
            trimStartMs = o.optLong("trimStartMs", 0),
            trimEndMs = o.optLong("trimEndMs", 0),
            referer = o.optString("referer").takeIf { it.isNotEmpty() },
            headers = o.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } } ?: emptyMap(),
            targetRef = o.optString("targetRef").takeIf { it.isNotEmpty() },
            savedUri = o.optString("savedUri").takeIf { it.isNotEmpty() },
            savedPath = o.optString("savedPath").takeIf { it.isNotEmpty() },
            events = events,
            audioFileName = o.optString("audioFileName").takeIf { it.isNotEmpty() },
            mergeContainer = o.optString("mergeContainer").takeIf { it.isNotEmpty() },
            sourceKey = o.optString("sourceKey").takeIf { it.isNotEmpty() },
            sourcePage = o.optString("sourcePage").takeIf { it.isNotEmpty() },
        )
    }
}
