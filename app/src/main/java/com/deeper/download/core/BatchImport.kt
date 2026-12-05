package com.deeper.download.core

/**
 * Turns pasted text into the links a batch import should offer, for the link-import
 * design in `docs/SPEC_scheduling_and_import.md`: the text may be one link per line
 * or any mixed text (a chat message, a web page copy-paste). The result is every
 * link in it — http/https URLs and magnet links — in order, without duplicates,
 * exactly what [extractAllSharedLinks] guarantees, reused here so imports and
 * shares behave the same way.
 */
fun parseBatchInput(text: String): List<String> = extractAllSharedLinks(text)

/**
 * Drops the links in [incoming] that are already in [existing] (e.g. already in
 * the downloads list), keeping the incoming order. [incoming] is expected to be
 * duplicate-free already, as [parseBatchInput] output is; this function only
 * filters against [existing], it does not de-duplicate [incoming] itself.
 */
fun dedupeAgainst(existing: Set<String>, incoming: List<String>): List<String> =
    incoming.filter { it !in existing }
