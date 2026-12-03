package com.deeper.download.core

private const val MAX_FILE_NAME_LENGTH = 120
private const val FALLBACK_FILE_NAME = "download"

/** Characters that cannot appear in a file name, plus all control characters. */
private val ILLEGAL_CHARS = Regex("""[/\\:*?"<>|\u0000-\u001F\u007F]""")
private val REPEATED_SPACES = Regex(""" +""")

/**
 * Makes an arbitrary name safe to save as a file, following the same length limit as
 * the existing `FileNames` (120 characters), with the exact rules chosen for this helper:
 *
 * - The characters `/ \ : * ? " < > |` and all control characters are **removed**
 *   (not replaced).
 * - Repeated spaces collapse into one; spaces and dots are trimmed from both ends.
 * - Arabic and other Unicode letters are kept as they are.
 * - If nothing usable is left, the result is `"download"`.
 * - Names longer than 120 characters are cut to 120, keeping the extension
 *   (the last dot suffix, when it is short enough to be one).
 */
fun sanitizeFileName(name: String): String {
    var s = name.replace(ILLEGAL_CHARS, "")
    s = s.replace(REPEATED_SPACES, " ").trim().trim('.', ' ')
    if (s.isEmpty()) return FALLBACK_FILE_NAME
    if (s.length > MAX_FILE_NAME_LENGTH) {
        val dot = s.lastIndexOf('.')
        val ext = if (dot > 0 && s.length - dot <= 10) s.substring(dot) else ""
        s = s.take(MAX_FILE_NAME_LENGTH - ext.length).trimEnd('.', ' ') + ext
        if (s.isEmpty()) return FALLBACK_FILE_NAME
    }
    return s
}

/**
 * Returns [name] unchanged when it is not in [existing]; otherwise inserts
 * `" (1)"`, `" (2)"`, … before the extension until the name is free
 * (`video.mp4` → `video (1).mp4`). The first free number wins, so gaps are filled.
 * Names are compared exactly (case-sensitive), and [name] is expected to be
 * sanitized already — see [sanitizeFileName].
 */
fun uniqueFileName(name: String, existing: Set<String>): String {
    if (name !in existing) return name
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = "$base ($n)$ext"
        if (candidate !in existing) return candidate
        n++
    }
}
