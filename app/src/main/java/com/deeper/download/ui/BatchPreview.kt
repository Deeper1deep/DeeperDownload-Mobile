package com.deeper.download.ui

import com.deeper.download.core.isDuplicateDownload
import com.deeper.download.core.parseBatchInput
import com.deeper.download.core.parseBatchInvalid

/**
 * What the batch import sheet can say about a pasted text before anything is
 * downloaded: the links that would be added ([fresh]) and the ones that would
 * be skipped because they are already in the downloads list ([duplicates]).
 * Pure and free of Android types so it can be unit-tested on the JVM.
 */
data class BatchPreview(
    val fresh: List<String>,
    val duplicates: List<String>,
    /** Pieces that look like links but are not valid; they are skipped, never downloaded. */
    val invalid: List<String> = emptyList(),
) {
    /** How many valid, unique links the text contained at all. */
    val total: Int get() = fresh.size + duplicates.size
}

/**
 * Reads [text] with the core batch parser (unique valid http/https links, in
 * order) and splits the result against [existingUrls] with the core duplicate
 * check, so spelling differences (host case, default port, fragment,
 * trailing slash) count as the same link.
 */
fun buildBatchPreview(text: String, existingUrls: Collection<String>): BatchPreview {
    val links = parseBatchInput(text)
    val duplicates = links.filter { isDuplicateDownload(it, existingUrls) }
    val duplicateSet = duplicates.toSet()
    return BatchPreview(links.filterNot { it in duplicateSet }, duplicates, parseBatchInvalid(text))
}
