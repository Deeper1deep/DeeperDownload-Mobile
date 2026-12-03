package com.deeper.download.ui

import com.deeper.download.core.FileCategory
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadsOrganizerTest {

    private fun item(
        id: Long,
        name: String = "file$id.bin",
        status: DownloadStatus = DownloadStatus.COMPLETED,
        category: FileCategory = FileCategory.OTHER,
        totalBytes: Long = 0,
        createdAt: Long = id,
    ) = DownloadItem(
        id = id, url = "https://example.com/$id", fileName = name, mimeType = null,
        category = category, totalBytes = totalBytes, downloadedBytes = 0,
        status = status, connections = 1, createdAt = createdAt,
    )

    @Test
    fun statusBuckets() {
        assertEquals(StatusGroup.ACTIVE, statusGroupOf(DownloadStatus.DOWNLOADING))
        assertEquals(StatusGroup.ACTIVE, statusGroupOf(DownloadStatus.SAVING))
        assertEquals(StatusGroup.ACTIVE, statusGroupOf(DownloadStatus.WAITING_NETWORK))
        assertEquals(StatusGroup.QUEUED, statusGroupOf(DownloadStatus.QUEUED))
        assertEquals(StatusGroup.QUEUED, statusGroupOf(DownloadStatus.PAUSED))
        assertEquals(StatusGroup.COMPLETED, statusGroupOf(DownloadStatus.COMPLETED))
        assertEquals(StatusGroup.FAILED, statusGroupOf(DownloadStatus.FAILED))
    }

    @Test
    fun statusGroupingOrdersBucketsAndDropsEmptyOnes() {
        val items = listOf(
            item(1, status = DownloadStatus.FAILED),
            item(2, status = DownloadStatus.COMPLETED),
            item(3, status = DownloadStatus.DOWNLOADING),
        )
        val sections = organizeDownloads(items, GroupMode.STATUS, SortMode.DATE)
        assertEquals(
            listOf(StatusGroup.ACTIVE, StatusGroup.COMPLETED, StatusGroup.FAILED),
            sections.map { it.statusGroup },
        )
        assertEquals(listOf(3L), sections[0].items.map { it.id })
    }

    @Test
    fun typeGroupingUsesCategoryOrder() {
        val items = listOf(
            item(1, category = FileCategory.AUDIO),
            item(2, category = FileCategory.VIDEO),
            item(3, category = FileCategory.VIDEO),
        )
        val sections = organizeDownloads(items, GroupMode.TYPE, SortMode.DATE)
        assertEquals(listOf(FileCategory.VIDEO, FileCategory.AUDIO), sections.map { it.category })
        assertEquals(2, sections[0].items.size)
    }

    @Test
    fun ungroupedIsOneSection() {
        val sections = organizeDownloads(listOf(item(1), item(2)), GroupMode.NONE, SortMode.DATE)
        assertEquals(1, sections.size)
        assertNull(sections[0].statusGroup)
        assertNull(sections[0].category)
    }

    @Test
    fun sortByDateIsNewestFirst() {
        val items = listOf(item(1, createdAt = 100), item(2, createdAt = 300), item(3, createdAt = 200))
        val sorted = organizeDownloads(items, GroupMode.NONE, SortMode.DATE)[0].items
        assertEquals(listOf(2L, 3L, 1L), sorted.map { it.id })
    }

    @Test
    fun sortByNameIgnoresCaseAndBreaksTiesByDate() {
        val items = listOf(
            item(1, name = "beta.mp4", createdAt = 100),
            item(2, name = "Alpha.mp4", createdAt = 100),
            item(3, name = "alpha.mp4", createdAt = 200),
        )
        val sorted = organizeDownloads(items, GroupMode.NONE, SortMode.NAME)[0].items
        assertEquals(listOf(3L, 2L, 1L), sorted.map { it.id })
    }

    @Test
    fun sortBySizeIsLargestFirst() {
        val items = listOf(
            item(1, totalBytes = 500),
            item(2, totalBytes = -1),
            item(3, totalBytes = 900),
        )
        val sorted = organizeDownloads(items, GroupMode.NONE, SortMode.SIZE)[0].items
        assertEquals(listOf(3L, 1L, 2L), sorted.map { it.id })
    }

    @Test
    fun sortingAppliesInsideGroupsToo() {
        val items = listOf(
            item(1, name = "zeta.mp4", status = DownloadStatus.COMPLETED),
            item(2, name = "alfa.mp4", status = DownloadStatus.COMPLETED),
        )
        val sections = organizeDownloads(items, GroupMode.STATUS, SortMode.NAME)
        assertEquals(listOf("alfa.mp4", "zeta.mp4"), sections[0].items.map { it.fileName })
    }
}
