package com.deeper.download.core

private const val MAX_DOWNLOAD_NAME = 120

/**
 * The file name for a download started from the browser's media sheet: the
 * page title, cleaned — never a CDN hash or a server-generated name.
 *
 * - The title goes through [sanitizeFileName]: illegal characters removed,
 *   repeated spaces collapsed, ends trimmed.
 * - A title that itself ends in something extension-like (`Movie.mp4`,
 *   `Show.S01E02`) keeps only its stem, so the real [extension] is not doubled.
 * - [qualifier] (a quality label such as `720p`) is appended after the
 *   title, before the extension: `Title 720p.mp4`.
 * - The result is capped at 120 characters before the collision suffix;
 *   when the name is already taken, [uniqueFileName] adds ` (1)`, ` (2)`, …
 * - A blank title falls back to [fallback], then to `video`.
 */
fun titleFileName(
    pageTitle: String?,
    fallback: String?,
    extension: String,
    qualifier: String? = null,
    existingNames: Set<String> = emptySet(),
): String {
    val raw = pageTitle?.takeIf { it.isNotBlank() }
        ?: fallback?.takeIf { it.isNotBlank() }
        ?: "video"
    var base = sanitizeFileName(raw)
    val dot = base.lastIndexOf('.')
    if (dot > 0) {
        val suffix = base.substring(dot + 1)
        if (suffix.length in 1..5 && suffix.all { it.isLetterOrDigit() }) {
            base = base.substring(0, dot).trimEnd()
        }
    }
    if (base.isEmpty() || base == "download") base = fallback?.let { sanitizeFileName(it) }?.takeIf { it != "download" } ?: "video"
    val qualifierPart = qualifier?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
    val ext = extension.trim().trimStart('.')
    val extPart = if (ext.isEmpty()) "" else ".$ext"
    val room = MAX_DOWNLOAD_NAME - qualifierPart.length - extPart.length
    if (base.length > room) base = base.take(room.coerceAtLeast(1)).trimEnd('.', ' ')
    return uniqueFileName("$base$qualifierPart$extPart", existingNames)
}
