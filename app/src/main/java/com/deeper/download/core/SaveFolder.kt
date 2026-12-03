package com.deeper.download.core

/**
 * True when [value] looks like a stored document-tree URI (what
 * ACTION_OPEN_DOCUMENT_TREE returns and the save-folder setting stores).
 * Anything else — blank, a plain path, another kind of URI — is not a
 * chosen save folder.
 */
fun isSaveFolderUri(value: String?): Boolean =
    !value.isNullOrBlank() && value.startsWith("content://") && value.contains("/tree/")

/**
 * The folder name a stored tree URI points at, for showing in Settings:
 * the last segment of the decoded document id
 * (`primary:Download/Deeper` → `Deeper`, `1234-5678:Music` → `Music`).
 * A volume root (`primary:`) reads as the volume name (`primary`).
 * Null when [value] is not a tree URI or names nothing.
 */
fun saveFolderDisplayName(value: String?): String? {
    if (!isSaveFolderUri(value)) return null
    val treePart = value!!.substringAfter("/tree/").substringBefore('/').substringBefore('?')
    val decoded = runCatching { java.net.URLDecoder.decode(treePart, "UTF-8") }.getOrNull() ?: return null
    val leaf = decoded.substringAfterLast('/').substringAfterLast(':').trim()
    if (leaf.isNotEmpty()) return leaf
    return decoded.removeSuffix(":").substringAfterLast('/').trim().ifEmpty { null }
}
