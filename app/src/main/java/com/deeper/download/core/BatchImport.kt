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

/**
 * The pieces of [text] that were clearly meant as web links but are not usable
 * ones: they start like a link ("http:", "https:", "www.") or contain "://", yet no valid
 * http(s) link can be taken from them (for example "htp://x.com", "https://",
 * "http://nodot"). Plain words and magnet links are not reported. Order of
 * appearance is kept and repeats are dropped. [parseBatchInput] ignores these
 * silently; this is what lets the import preview say how many were skipped.
 */
fun parseBatchInvalid(text: String): List<String> =
    text.split(Regex("\\s+"))
        .map { it.trim().trimStart('(', '[', '{', '<', '"', '\'').trimEnd('>', '.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '،', '؛') }
        .filter { it.isNotEmpty() }
        .filter { token ->
            val lower = token.lowercase()
            !lower.startsWith("magnet:") &&
                (lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("www.") || lower.contains("://")) &&
                !isValidLink(token) && extractFirstUrl(token) == null
        }
        .distinct()
