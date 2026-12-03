package com.deeper.download.core

/**
 * The file name a rename should use, or null when the request changes nothing.
 *
 * The current file's extension is always kept: the user edits the name, and if
 * they type the same extension themselves it is not doubled. Illegal characters
 * are removed by [sanitizeFileName] (a name made only of them falls back to
 * "download" plus the extension). A result that collides with one of
 * [existingNames] — the names of the *other* downloads — gets " (1)", " (2)",
 * ... from [uniqueFileName]. A blank input, or one that cleans up to the
 * current name, returns null so the caller can treat the rename as a no-op.
 */
fun renamedFileName(currentName: String, userInput: String, existingNames: Set<String>): String? {
    val typed = userInput.trim()
    if (typed.isEmpty()) return null
    val dot = currentName.lastIndexOf('.')
    val ext = if (dot > 0) currentName.substring(dot + 1) else ""
    val typedBase = if (ext.isNotEmpty() && typed.endsWith(".$ext", ignoreCase = true)) {
        typed.dropLast(ext.length + 1)
    } else {
        typed
    }
    val cleanBase = sanitizeFileName(typedBase)
    val candidate = if (ext.isEmpty()) cleanBase else "$cleanBase.$ext"
    if (candidate == currentName) return null
    return uniqueFileName(candidate, existingNames - currentName)
}

/**
 * Splits a file name into the part the user edits and its extension (with the
 * leading dot, or "" when there is none), for a rename field that shows the
 * extension separately. A leading dot (".hidden") is part of the name, the
 * same rule [renamedFileName] uses.
 */
fun splitNameExtension(fileName: String): Pair<String, String> {
    val dot = fileName.lastIndexOf('.')
    return if (dot > 0) fileName.substring(0, dot) to fileName.substring(dot) else fileName to ""
}
