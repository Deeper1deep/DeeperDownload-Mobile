package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export formats for the downloads list. Both formatters sort by
 * (createdAt, id) first, so the same list always exports byte-identical
 * output regardless of the order the items were handed in.
 */
private fun List<DownloadItem>.sortedForExport(): List<DownloadItem> =
    sortedWith(compareBy({ it.createdAt }, { it.id }))

/** The downloads' links, one per line. An empty list exports as an empty text. */
fun formatLinksTxt(items: List<DownloadItem>): String {
    val sorted = items.sortedForExport()
    if (sorted.isEmpty()) return ""
    return sorted.joinToString("\n") { it.url } + "\n"
}

/**
 * The full download records as a JSON array (indented). Optional fields are
 * omitted when absent. Escaping is org.json's, so any URL or file name
 * round-trips through a JSON parser unchanged.
 */
fun formatDownloadsJson(items: List<DownloadItem>): String {
    val array = JSONArray()
    items.sortedForExport().forEach { item ->
        val obj = JSONObject()
        obj.put("id", item.id)
        obj.put("url", item.url)
        obj.put("fileName", item.fileName)
        obj.put("status", item.status.name)
        obj.put("category", item.category.name)
        obj.put("totalBytes", item.totalBytes)
        obj.put("downloadedBytes", item.downloadedBytes)
        obj.put("createdAt", item.createdAt)
        item.mimeType?.let { obj.put("mimeType", it) }
        item.savedPath?.let { obj.put("savedPath", it) }
        item.errorCode?.let { obj.put("errorCode", it) }
        array.put(obj)
    }
    return array.toString(2)
}
