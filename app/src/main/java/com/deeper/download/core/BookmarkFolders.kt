package com.deeper.download.core

/** One bookmark folder. A null [parentId] puts it at the root level; folders may nest. */
data class BookmarkFolder(val id: String, val name: String, val parentId: String? = null)

/** One bookmark inside a folder (a null [folderId] is the root). [order] drives the manual sort. */
data class FolderBookmark(
    val url: String,
    val title: String,
    val addedAt: Long,
    val folderId: String? = null,
    val order: Int = 0,
)

/** The whole bookmark library: folders plus foldered bookmarks. */
data class BookmarkLibrary(
    val folders: List<BookmarkFolder> = emptyList(),
    val bookmarks: List<FolderBookmark> = emptyList(),
) {
    fun folder(id: String?): BookmarkFolder? = if (id == null) null else folders.firstOrNull { it.id == id }
}

/** Builds a library from the flat bookmark list of the old storage format: everything lands at the root. */
fun libraryFromFlat(bookmarks: List<Bookmark>): BookmarkLibrary =
    BookmarkLibrary(
        bookmarks = bookmarks.mapIndexed { i, b -> FolderBookmark(b.url, b.title, b.addedAt, folderId = null, order = i) },
    )

/** The flat view of the library (every bookmark, newest first) for the browser's quick sheet and star. */
fun BookmarkLibrary.toFlatBookmarks(): List<Bookmark> =
    bookmarks.sortedByDescending { it.addedAt }.map { Bookmark(it.url, it.title, it.addedAt) }

/** Ids of [id] and every folder below it. */
fun BookmarkLibrary.descendantFolderIds(id: String): Set<String> {
    val out = LinkedHashSet<String>()
    val queue = ArrayDeque<String>()
    queue.add(id)
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (!out.add(current)) continue
        folders.filter { it.parentId == current }.forEach { queue.add(it.id) }
    }
    return out
}

/** The folder chain from the root down to folder [id] (itself last), for breadcrumbs. Empty for the root. */
fun BookmarkLibrary.folderPath(id: String?): List<BookmarkFolder> {
    if (id == null) return emptyList()
    val chain = ArrayList<BookmarkFolder>()
    val seen = HashSet<String>()
    var current = folder(id)
    while (current != null && seen.add(current.id)) {
        chain.add(current)
        current = folder(current.parentId)
    }
    return chain.reversed()
}

/** Adds a folder; null when the name is blank or the parent does not exist. */
fun BookmarkLibrary.createFolder(id: String, name: String, parentId: String?): BookmarkLibrary? {
    val clean = name.trim()
    if (clean.isEmpty()) return null
    if (parentId != null && folder(parentId) == null) return null
    if (folders.any { it.id == id }) return null
    return copy(folders = folders + BookmarkFolder(id, clean, parentId))
}

/** Renames a folder; a blank name keeps the library unchanged. */
fun BookmarkLibrary.renameFolder(id: String, name: String): BookmarkLibrary {
    val clean = name.trim()
    if (clean.isEmpty()) return this
    return copy(folders = folders.map { if (it.id == id) it.copy(name = clean) else it })
}

/**
 * Deletes folder [id]. With [moveContentsToRoot], its bookmarks go to the
 * root and its child folders move up to the deleted folder's parent;
 * without it, the whole subtree (folders and their bookmarks) is deleted.
 */
fun BookmarkLibrary.deleteFolder(id: String, moveContentsToRoot: Boolean): BookmarkLibrary {
    val target = folder(id) ?: return this
    return if (moveContentsToRoot) {
        copy(
            folders = folders
                .filterNot { it.id == id }
                .map { if (it.parentId == id) it.copy(parentId = target.parentId) else it },
            bookmarks = bookmarks.map { if (it.folderId == id) it.copy(folderId = null) else it },
        )
    } else {
        val gone = descendantFolderIds(id)
        copy(
            folders = folders.filterNot { it.id in gone },
            bookmarks = bookmarks.filterNot { it.folderId in gone },
        )
    }
}

/**
 * Moves folder [id] under [newParentId] (null = root). Returns null when
 * the move would create a cycle (into itself or one of its descendants)
 * or the new parent does not exist.
 */
fun BookmarkLibrary.moveFolder(id: String, newParentId: String?): BookmarkLibrary? {
    if (folder(id) == null) return null
    if (newParentId != null) {
        if (folder(newParentId) == null) return null
        if (newParentId == id || newParentId in descendantFolderIds(id)) return null
    }
    return copy(folders = folders.map { if (it.id == id) it.copy(parentId = newParentId) else it })
}

/** Adds a bookmark; null when the same URL already exists in the same folder (the duplicate rule). */
fun BookmarkLibrary.addBookmark(bookmark: FolderBookmark): BookmarkLibrary? {
    if (bookmarks.any { it.url == bookmark.url && it.folderId == bookmark.folderId }) return null
    if (bookmark.folderId != null && folder(bookmark.folderId) == null) return null
    val nextOrder = (bookmarks.filter { it.folderId == bookmark.folderId }.maxOfOrNull { it.order } ?: -1) + 1
    return copy(bookmarks = bookmarks + bookmark.copy(order = nextOrder))
}

/** Removes the bookmark identified by its URL within one folder. */
fun BookmarkLibrary.removeBookmark(url: String, folderId: String?): BookmarkLibrary =
    copy(bookmarks = bookmarks.filterNot { it.url == url && it.folderId == folderId })

/** Removes a URL from every folder (the browser star toggles across the whole library). */
fun BookmarkLibrary.removeBookmarkEverywhere(url: String): BookmarkLibrary =
    copy(bookmarks = bookmarks.filterNot { it.url == url })

/** True when [url] is bookmarked in any folder. */
fun BookmarkLibrary.containsUrl(url: String): Boolean = bookmarks.any { it.url == url }

/**
 * Edits one bookmark's title and URL. Returns null when the new URL would
 * duplicate another bookmark in the same folder.
 */
fun BookmarkLibrary.editBookmark(folderId: String?, url: String, newTitle: String, newUrl: String): BookmarkLibrary? {
    val cleanUrl = newUrl.trim()
    if (cleanUrl.isEmpty()) return null
    if (bookmarks.any { it.url == cleanUrl && it.folderId == folderId && it.url != url }) return null
    return copy(
        bookmarks = bookmarks.map {
            if (it.url == url && it.folderId == folderId) it.copy(title = newTitle.trim(), url = cleanUrl) else it
        },
    )
}

/** Moves one bookmark to another folder; null when the target folder already holds that URL. */
fun BookmarkLibrary.moveBookmark(url: String, fromFolderId: String?, toFolderId: String?): BookmarkLibrary? {
    if (toFolderId != null && folder(toFolderId) == null) return null
    if (bookmarks.any { it.url == url && it.folderId == toFolderId }) return null
    val moving = bookmarks.firstOrNull { it.url == url && it.folderId == fromFolderId } ?: return null
    val nextOrder = (bookmarks.filter { it.folderId == toFolderId }.maxOfOrNull { it.order } ?: -1) + 1
    return copy(
        bookmarks = bookmarks.map {
            if (it.url == url && it.folderId == fromFolderId) moving.copy(folderId = toFolderId, order = nextOrder) else it
        },
    )
}

/** How a folder's bookmarks are sorted in the manager. */
enum class BookmarkSort { MANUAL, NAME, DATE }

/** Sorts bookmarks: MANUAL by their stored order, NAME by title (search-normalized), DATE newest first. */
fun sortFolderBookmarks(bookmarks: List<FolderBookmark>, sort: BookmarkSort): List<FolderBookmark> = when (sort) {
    BookmarkSort.MANUAL -> bookmarks.sortedWith(compareBy({ it.order }, { -it.addedAt }))
    BookmarkSort.NAME -> bookmarks.sortedBy { normalizeSearchText(it.title) }
    BookmarkSort.DATE -> bookmarks.sortedByDescending { it.addedAt }
}

/** The child folders of [parentId] (null = root level), sorted by name. */
fun BookmarkLibrary.childFolders(parentId: String?): List<BookmarkFolder> =
    folders.filter { it.parentId == parentId }.sortedBy { normalizeSearchText(it.name) }

/** The bookmarks directly inside [folderId] (null = root), sorted as asked. */
fun BookmarkLibrary.bookmarksIn(folderId: String?, sort: BookmarkSort = BookmarkSort.MANUAL): List<FolderBookmark> =
    sortFolderBookmarks(bookmarks.filter { it.folderId == folderId }, sort)

/** Bookmarks matching [query] (title or URL) across all folders. */
fun BookmarkLibrary.searchBookmarks(query: String): List<FolderBookmark> =
    if (query.isBlank()) bookmarks else bookmarks.filter { textMatches(query, it.title, it.url) }
