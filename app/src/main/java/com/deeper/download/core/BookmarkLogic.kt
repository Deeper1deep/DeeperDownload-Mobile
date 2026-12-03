package com.deeper.download.core

/** One bookmarked page, as the browser spec in `docs/SPEC_browser_tabs_history.md` stores it. */
data class Bookmark(val url: String, val title: String, val addedAt: Long)

/**
 * Bookmark-list operations for the browser in `docs/SPEC_browser_tabs_history.md`:
 * bookmarks are de-duplicated by URL and kept newest-first, like the history list
 * in [HistoryLogic]. URLs are compared as exact strings; normalising them is the
 * caller's job. No list passed in is ever modified.
 */

/** Adds [bookmark] at the top. If its URL is already bookmarked, the list is returned unchanged. */
fun addBookmark(bookmarks: List<Bookmark>, bookmark: Bookmark): List<Bookmark> {
    if (bookmarks.any { it.url == bookmark.url }) return bookmarks
    return listOf(bookmark) + bookmarks
}

/** Removes the bookmark with [url]. Removing a URL that is not bookmarked changes nothing. */
fun removeBookmark(bookmarks: List<Bookmark>, url: String): List<Bookmark> =
    bookmarks.filterNot { it.url == url }

/** True when [url] is in the bookmark list. */
fun isBookmarked(bookmarks: List<Bookmark>, url: String): Boolean =
    bookmarks.any { it.url == url }

/** The star-button behaviour: removes [bookmark]'s URL when bookmarked, adds it when not. */
fun toggleBookmark(bookmarks: List<Bookmark>, bookmark: Bookmark): List<Bookmark> =
    if (isBookmarked(bookmarks, bookmark.url)) removeBookmark(bookmarks, bookmark.url)
    else addBookmark(bookmarks, bookmark)
