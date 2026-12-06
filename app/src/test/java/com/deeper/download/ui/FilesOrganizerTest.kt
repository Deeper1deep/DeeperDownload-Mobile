package com.deeper.download.ui

import com.deeper.download.core.FileCategory
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class FilesOrganizerTest {
    private fun item(
        id: Long,
        name: String,
        category: FileCategory = FileCategory.OTHER,
        totalBytes: Long = 0,
        createdAt: Long = id,
    ) = DownloadItem(
        id = id, url = "https://example.com/$id", fileName = name, mimeType = null,
        category = category, totalBytes = totalBytes, downloadedBytes = 0,
        status = DownloadStatus.COMPLETED, connections = 1, createdAt = createdAt,
    )

    private val files = listOf(
        item(1, "beta.mp4", FileCategory.VIDEO, totalBytes = 500),
        item(2, "Alpha.zip", FileCategory.ARCHIVE, totalBytes = 900),
        item(3, "gamma.mp3", FileCategory.AUDIO, totalBytes = 100),
    )

    private fun ids(list: List<DownloadItem>) = list.map { it.id }

    @Test
    fun dateSortsNewestFirst() {
        assertEquals(listOf(3L, 2L, 1L), ids(filterSortFiles(files, null, "", SortMode.DATE)))
    }

    @Test
    fun nameSortIsCaseInsensitive() {
        assertEquals(listOf(2L, 1L, 3L), ids(filterSortFiles(files, null, "", SortMode.NAME)))
    }

    @Test
    fun sizeSortsBiggestFirst() {
        assertEquals(listOf(2L, 1L, 3L), ids(filterSortFiles(files, null, "", SortMode.SIZE)))
    }

    @Test
    fun queryMatchesNamesIgnoringCase() {
        assertEquals(listOf(2L), ids(filterSortFiles(files, null, "  ALPHA ", SortMode.DATE)))
    }

    @Test
    fun categoryRestrictsTheList() {
        assertEquals(listOf(3L), ids(filterSortFiles(files, FileCategory.AUDIO, "", SortMode.DATE)))
        assertEquals(emptyList<Long>(), ids(filterSortFiles(files, FileCategory.AUDIO, "beta", SortMode.DATE)))
    }
}
