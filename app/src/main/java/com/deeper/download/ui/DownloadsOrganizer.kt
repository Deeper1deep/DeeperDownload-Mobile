package com.deeper.download.ui

import com.deeper.download.core.FileCategory
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus

/** How the downloads list is grouped. */
enum class GroupMode { NONE, STATUS, TYPE }

/** How downloads are ordered inside a group (and in the whole list when ungrouped). */
enum class SortMode { DATE, NAME, SIZE }

/** The four status buckets the list groups by. Paused counts as queued: it waits for the user, not the network. */
enum class StatusGroup { ACTIVE, QUEUED, COMPLETED, FAILED }

fun statusGroupOf(status: DownloadStatus): StatusGroup = when (status) {
    DownloadStatus.DOWNLOADING, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK -> StatusGroup.ACTIVE
    DownloadStatus.QUEUED, DownloadStatus.PAUSED -> StatusGroup.QUEUED
    DownloadStatus.COMPLETED -> StatusGroup.COMPLETED
    DownloadStatus.FAILED -> StatusGroup.FAILED
}

/** One headed block of the downloads list. Exactly one of the keys is set, unless ungrouped. */
data class DownloadSection(
    val statusGroup: StatusGroup?,
    val category: FileCategory?,
    val items: List<DownloadItem>,
)

private fun downloadComparator(sortMode: SortMode): Comparator<DownloadItem> = when (sortMode) {
    SortMode.DATE -> compareByDescending { it.createdAt }
    SortMode.NAME -> Comparator { a: DownloadItem, b: DownloadItem ->
        val byName = String.CASE_INSENSITIVE_ORDER.compare(a.fileName, b.fileName)
        if (byName != 0) byName else b.createdAt.compareTo(a.createdAt)
    }
    SortMode.SIZE -> compareByDescending<DownloadItem> { it.totalBytes }
        .thenByDescending { it.createdAt }
}

/**
 * Groups [items] and sorts inside each group. Groups come in a fixed order
 * (status buckets in [StatusGroup] order, types in [FileCategory] order) and
 * empty groups are dropped. Ungrouped, the result is a single section.
 */
fun organizeDownloads(
    items: List<DownloadItem>,
    groupMode: GroupMode,
    sortMode: SortMode,
): List<DownloadSection> {
    val sorted = items.sortedWith(downloadComparator(sortMode))
    return when (groupMode) {
        GroupMode.NONE -> listOf(DownloadSection(null, null, sorted))
        GroupMode.STATUS -> StatusGroup.entries.mapNotNull { group ->
            val inGroup = sorted.filter { statusGroupOf(it.status) == group }
            if (inGroup.isEmpty()) null else DownloadSection(group, null, inGroup)
        }
        GroupMode.TYPE -> FileCategory.entries.mapNotNull { category ->
            val inGroup = sorted.filter { it.category == category }
            if (inGroup.isEmpty()) null else DownloadSection(null, category, inGroup)
        }
    }
}
