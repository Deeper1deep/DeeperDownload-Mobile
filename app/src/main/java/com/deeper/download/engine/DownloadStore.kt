package com.deeper.download.engine

import com.deeper.download.core.FileCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keeps the download list on disk so it survives restarts. Live values (speed) are not saved. */
class DownloadStore(private val file: File) {

    fun load(): List<DownloadItem> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i -> runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull() }
        } catch (e: Exception) {
            // Keep the unreadable file for inspection instead of silently overwriting it.
            runCatching { file.renameTo(File(file.path + ".bad")) }
            emptyList()
        }
    }

    fun save(items: List<DownloadItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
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
        i.mimeType?.let { o.put("mimeType", it) }
        i.errorCode?.let { o.put("errorCode", it) }
        i.validator?.let { o.put("validator", it) }
        i.resumable?.let { o.put("resumable", it) }
        i.referer?.let { o.put("referer", it) }
        i.targetRef?.let { o.put("targetRef", it) }
        i.savedUri?.let { o.put("savedUri", it) }
        i.savedPath?.let { o.put("savedPath", it) }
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
            referer = o.optString("referer").takeIf { it.isNotEmpty() },
            targetRef = o.optString("targetRef").takeIf { it.isNotEmpty() },
            savedUri = o.optString("savedUri").takeIf { it.isNotEmpty() },
            savedPath = o.optString("savedPath").takeIf { it.isNotEmpty() },
            events = events,
        )
    }
}
