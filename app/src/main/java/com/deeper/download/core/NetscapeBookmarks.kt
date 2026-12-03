package com.deeper.download.core

/** One bookmark read from a Netscape bookmark file, with the folder path it sat in (root first). */
data class NetscapeBookmark(
    val url: String,
    val title: String,
    val addDateSec: Long?,
    val folderPath: List<String>,
)

/** A parsed Netscape file: its bookmarks, and every folder path it declares (including empty folders). */
data class NetscapeImport(
    val bookmarks: List<NetscapeBookmark>,
    val folderPaths: List<List<String>>,
)

/** How a merge of an import into the library went. */
data class BookmarkMergeStats(val added: Int, val skippedDuplicates: Int, val foldersCreated: Int)

private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""")

/** Decodes the HTML entities bookmark files use, including numeric ones. Unknown entities are left as-is. */
fun decodeHtmlEntities(text: String): String = ENTITY.replace(text) { m ->
    val body = m.groupValues[1]
    when {
        body.startsWith("#x") || body.startsWith("#X") ->
            body.substring(2).toIntOrNull(16)?.let { if (it in 0..0x10FFFF) it.toChar().toString() else m.value } ?: m.value
        body.startsWith("#") ->
            body.substring(1).toIntOrNull()?.let { if (it in 0..0x10FFFF) it.toChar().toString() else m.value } ?: m.value
        body == "amp" -> "&"
        body == "lt" -> "<"
        body == "gt" -> ">"
        body == "quot" -> "\""
        body == "apos" -> "'"
        else -> m.value
    }
}

/** Escapes text for a bookmark file (element text and attribute values). */
fun escapeHtml(text: String): String = buildString(text.length) {
    for (ch in text) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            else -> append(ch)
        }
    }
}

private val TOKEN = Regex(
    """<H3[^>]*>(.*?)</H3>|<A\s[^>]*?HREF\s*=\s*"([^"]*)"([^>]*)>(.*?)</A>|<A\s[^>]*?HREF\s*=\s*'([^']*)'([^>]*)>(.*?)</A>|<DL>|</DL>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val ADD_DATE = Regex("""ADD_DATE\s*=\s*"(\d+)"""", RegexOption.IGNORE_CASE)

/**
 * Parses a Netscape bookmark file (the Chrome/Firefox export format).
 * Tolerant by design: missing ADD_DATE gives a null date, single-quoted
 * attributes work, unknown tags are ignored, and a bookmark without an
 * HREF is skipped. Folder nesting follows the <DL> structure, as in real
 * exports.
 */
fun parseNetscapeBookmarks(text: String): NetscapeImport {
    val bookmarks = ArrayList<NetscapeBookmark>()
    val folderPaths = LinkedHashSet<List<String>>()
    // The folder stack; a null element marks the root <DL>.
    val stack = ArrayList<String?>()
    var pendingFolder: String? = null

    for (m in TOKEN.findAll(text)) {
        val token = m.value
        when {
            token.startsWith("<DL", ignoreCase = true) -> {
                stack.add(pendingFolder)
                if (pendingFolder != null) {
                    folderPaths.add(stack.filterNotNull())
                }
                pendingFolder = null
            }
            token.startsWith("</DL", ignoreCase = true) -> {
                if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            }
            token.startsWith("<H3", ignoreCase = true) -> {
                pendingFolder = decodeHtmlEntities(m.groupValues[1]).trim()
            }
            token.startsWith("<A", ignoreCase = true) -> {
                val doubleQuoted = m.groupValues[2].isNotEmpty() || m.groups[2] != null
                val url = decodeHtmlEntities(if (doubleQuoted) m.groupValues[2] else m.groupValues[5]).trim()
                if (url.isEmpty()) continue
                val attrs = if (doubleQuoted) m.groupValues[3] else m.groupValues[6]
                val title = decodeHtmlEntities(if (doubleQuoted) m.groupValues[4] else m.groupValues[7]).trim()
                bookmarks += NetscapeBookmark(
                    url = url,
                    title = title.ifBlank { url },
                    addDateSec = ADD_DATE.find(attrs)?.groupValues?.get(1)?.toLongOrNull(),
                    folderPath = stack.filterNotNull(),
                )
            }
        }
    }
    return NetscapeImport(bookmarks, folderPaths.toList())
}

/** Writes the library as a Netscape bookmark file, folders nested, ready for Chrome/Firefox import. */
fun writeNetscapeBookmarks(library: BookmarkLibrary): String {
    val sb = StringBuilder()
    sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
    sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
    sb.append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
    writeLevel(sb, library, parentId = null, indent = 1)
    sb.append("</DL><p>\n")
    return sb.toString()
}

private fun writeLevel(sb: StringBuilder, library: BookmarkLibrary, parentId: String?, indent: Int) {
    val pad = "    ".repeat(indent)
    for (bookmark in library.bookmarksIn(parentId, BookmarkSort.MANUAL)) {
        sb.append(pad)
            .append("<DT><A HREF=\"").append(escapeHtml(bookmark.url))
            .append("\" ADD_DATE=\"").append(bookmark.addedAt / 1000).append("\">")
            .append(escapeHtml(bookmark.title)).append("</A>\n")
    }
    for (folder in library.childFolders(parentId)) {
        sb.append(pad).append("<DT><H3>").append(escapeHtml(folder.name)).append("</H3>\n")
        sb.append(pad).append("<DL><p>\n")
        writeLevel(sb, library, folder.id, indent + 1)
        sb.append(pad).append("</DL><p>\n")
    }
}

/**
 * Merges a parsed import into [library]: folders are matched (or
 * created) by their path names, and a bookmark whose URL already exists
 * in the target folder is skipped — the same duplicate rule as manual
 * adds. [newFolderId] supplies ids for created folders (the caller
 * passes a UUID source; tests pass a counter).
 */
fun mergeNetscapeImport(
    library: BookmarkLibrary,
    import: NetscapeImport,
    newFolderId: () -> String,
): Pair<BookmarkLibrary, BookmarkMergeStats> {
    var lib = library
    var foldersCreated = 0
    var added = 0
    var skipped = 0

    // Resolve (creating when needed) the folder id for one path; null path = root.
    fun folderIdFor(path: List<String>): String? {
        var parent: String? = null
        for (name in path) {
            val existing = lib.folders.firstOrNull { it.parentId == parent && it.name == name }
            if (existing != null) {
                parent = existing.id
            } else {
                val id = newFolderId()
                lib = lib.createFolder(id, name, parent) ?: lib
                if (lib.folder(id) != null) foldersCreated++
                parent = id
            }
        }
        return parent
    }

    for (path in import.folderPaths) folderIdFor(path)
    for (bookmark in import.bookmarks) {
        val folderId = folderIdFor(bookmark.folderPath)
        val candidate = FolderBookmark(
            url = bookmark.url,
            title = bookmark.title,
            addedAt = (bookmark.addDateSec ?: 0L) * 1000,
            folderId = folderId,
        )
        val next = lib.addBookmark(candidate)
        if (next == null) {
            skipped++
        } else {
            lib = next
            added++
        }
    }
    return lib to BookmarkMergeStats(added, skipped, foldersCreated)
}
