package com.deeper.download.core

/** A page saved to read later. Only the link is kept, not the page content. */
data class ReadingItem(val url: String, val title: String, val addedAt: Long, val read: Boolean = false)

const val MAX_READING_ITEMS = 500

/** Puts a web page at the top; saving it again moves it up and marks it unread. */
fun addToReadingList(list: List<ReadingItem>, url: String, title: String, now: Long): List<ReadingItem> {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return list
    return (listOf(ReadingItem(url, title.ifBlank { url }, now)) + list.filterNot { it.url == url }).take(MAX_READING_ITEMS)
}

fun setRead(list: List<ReadingItem>, url: String, read: Boolean): List<ReadingItem> =
    list.map { if (it.url == url) it.copy(read = read) else it }

fun removeFromReadingList(list: List<ReadingItem>, url: String): List<ReadingItem> = list.filterNot { it.url == url }
