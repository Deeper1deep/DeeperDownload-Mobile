package com.deeper.download.core

/** One site tile on the browser's home screen. */
data class Shortcut(val id: String, val title: String, val url: String)

const val MAX_SHORTCUTS = 16

/** The tiles a new install starts with. */
fun defaultShortcuts(): List<Shortcut> = QUICK_LINKS.map { Shortcut(it.id, it.name, it.url) }

/** A typed address as a web URL, or null when it is not one (search words, other schemes). */
fun shortcutUrl(input: String): String? {
    val text = input.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    val url = when {
        text.startsWith("http://", true) || text.startsWith("https://", true) -> text
        "://" in text -> return null
        else -> "https://$text"
    }
    val host = siteHost(url) ?: return null
    return url.takeIf { '.' in host }
}

/** Adds a tile; null when the address is not valid or the grid is full. */
fun addShortcut(list: List<Shortcut>, id: String, title: String, address: String): List<Shortcut>? {
    val url = shortcutUrl(address) ?: return null
    if (list.size >= MAX_SHORTCUTS) return null
    val name = title.trim().ifEmpty { siteHost(url).orEmpty() }
    return list + Shortcut(id, name, url)
}

/** Changes a tile in place; null when the address is not valid. */
fun editShortcut(list: List<Shortcut>, id: String, title: String, address: String): List<Shortcut>? {
    val url = shortcutUrl(address) ?: return null
    val name = title.trim().ifEmpty { siteHost(url).orEmpty() }
    return list.map { if (it.id == id) Shortcut(id, name, url) else it }
}

fun removeShortcut(list: List<Shortcut>, id: String): List<Shortcut> = list.filterNot { it.id == id }
