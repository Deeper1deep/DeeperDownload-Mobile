package com.deeper.download.core

/**
 * The extension of a file name: lower case, without the dot, `""` when there is
 * none. A query string or fragment accidentally left on the name (`a.mp4?x=1`)
 * is cut off first, and only the part after the last dot of the last path
 * segment counts — so `archive.tar.gz` gives `"gz"`, `.gitignore` gives `""`,
 * and `file.` gives `""`.
 */
fun extensionOf(fileName: String): String {
    val clean = fileName.substringBefore('?').substringBefore('#')
    val segment = clean.substringAfterLast('/')
    val dot = segment.lastIndexOf('.')
    if (dot <= 0 || dot == segment.lastIndex) return ""
    return segment.substring(dot + 1).lowercase()
}

private val CATEGORY_BY_EXTENSION: Map<String, String> = buildMap {
    listOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "flv", "avi", "wmv", "ts", "mpg", "mpeg")
        .forEach { put(it, "video") }
    listOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "weba", "wma")
        .forEach { put(it, "audio") }
    listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg")
        .forEach { put(it, "image") }
    listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "iso")
        .forEach { put(it, "archive") }
    listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "epub", "csv")
        .forEach { put(it, "document") }
    listOf("apk", "apks", "xapk")
        .forEach { put(it, "apk") }
}

/**
 * What kind of file a name points to, from its extension only: one of
 * `"video"`, `"audio"`, `"image"`, `"archive"`, `"document"`, `"apk"` or
 * `"other"`. The extension lists match the existing `FileCategories` in this
 * package, except that this helper has no `"torrent"` answer (per its contract),
 * so `.torrent` files land in `"other"` here. Matching is case-insensitive, and
 * names without a usable extension are `"other"`.
 */
fun fileCategory(fileName: String): String =
    CATEGORY_BY_EXTENSION[extensionOf(fileName)] ?: "other"
