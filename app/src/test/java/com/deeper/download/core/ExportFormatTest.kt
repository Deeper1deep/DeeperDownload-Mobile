package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ExportFormatTest {

    private fun item(
        id: Long,
        url: String = "https://example.com/$id",
        name: String = "file$id.bin",
        createdAt: Long = id * 100,
        status: DownloadStatus = DownloadStatus.COMPLETED,
    ) = DownloadItem(
        id = id, url = url, fileName = name, mimeType = null,
        category = FileCategory.OTHER, totalBytes = 10, downloadedBytes = 10,
        status = status, connections = 1, createdAt = createdAt,
    )

    @Test
    fun linksTxtIsOnePerLineInStableOrder() {
        val items = listOf(item(3), item(1), item(2))
        assertEquals(
            "https://example.com/1\nhttps://example.com/2\nhttps://example.com/3\n",
            formatLinksTxt(items),
        )
    }

    @Test
    fun linksTxtOfEmptyListIsEmpty() {
        assertEquals("", formatLinksTxt(emptyList()))
    }

    @Test
    fun jsonRoundTripsAndKeepsStableOrder() {
        val items = listOf(item(2), item(1))
        val parsed = JSONArray(formatDownloadsJson(items))
        assertEquals(2, parsed.length())
        assertEquals(1L, parsed.getJSONObject(0).getLong("id"))
        assertEquals("https://example.com/1", parsed.getJSONObject(0).getString("url"))
        assertEquals("COMPLETED", parsed.getJSONObject(0).getString("status"))
        assertEquals(2L, parsed.getJSONObject(1).getLong("id"))
    }

    @Test
    fun jsonEscapesSpecialCharacters() {
        val tricky = item(1, url = "https://example.com/f?a=1&b=\"x\"", name = "quo\"te\\back.zip")
        val parsed = JSONArray(formatDownloadsJson(listOf(tricky)))
        val obj = parsed.getJSONObject(0)
        assertEquals("https://example.com/f?a=1&b=\"x\"", obj.getString("url"))
        assertEquals("quo\"te\\back.zip", obj.getString("fileName"))
    }

    @Test
    fun jsonOmitsAbsentOptionalFields() {
        val parsed = JSONArray(formatDownloadsJson(listOf(item(1))))
        val obj = parsed.getJSONObject(0)
        assertFalse(obj.has("mimeType"))
        assertFalse(obj.has("savedPath"))
        assertFalse(obj.has("errorCode"))
    }

    @Test
    fun jsonOfEmptyListIsAnEmptyArray() {
        assertEquals("[]", formatDownloadsJson(emptyList()))
    }
}
