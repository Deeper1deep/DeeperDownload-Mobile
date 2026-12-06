package com.deeper.download.ui

import com.deeper.download.core.FileCategory
import com.deeper.download.engine.DownloadItem

/**
 * The finished files the file manager shows: limited to [category] when one is
 * chosen, to names containing [query] (case-insensitive, blank = everything),
 * and ordered by [sort]: newest first, name A-Z, or biggest first.
 * Pure and Android-free so it can be unit-tested on the JVM.
 */
fun filterSortFiles(
    items: List<DownloadItem>,
    category: FileCategory?,
    query: String,
    sort: SortMode,
): List<DownloadItem> {
    val q = query.trim()
    val kept = items.filter { item ->
        (category == null || item.category == category) &&
            (q.isEmpty() || item.fileName.contains(q, ignoreCase = true))
    }
    val byName = Comparator<DownloadItem> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.fileName, b.fileName) }
    return when (sort) {
        SortMode.DATE -> kept.sortedByDescending { it.createdAt }
        SortMode.NAME -> kept.sortedWith(byName)
        SortMode.SIZE -> kept.sortedByDescending { maxOf(it.totalBytes, it.downloadedBytes) }
    }
}
