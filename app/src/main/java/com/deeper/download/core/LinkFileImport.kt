package com.deeper.download.core

/**
 * Parses a links file (the `.txt` import format): one link per line.
 *
 * Blank lines are ignored, lines whose first non-space character is `#` are
 * comments, and any other line contributes the first link it contains (an
 * http/https URL or a magnet link) — lines without a link are skipped.
 * Duplicates are dropped, keeping the first occurrence. CRLF files work:
 * the carriage return is part of the line's trailing whitespace.
 */
fun parseLinkFile(content: String): List<String> {
    val kept = content.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .joinToString("\n")
    return extractAllSharedLinks(kept)
}
