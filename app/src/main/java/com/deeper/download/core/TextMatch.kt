package com.deeper.download.core

/**
 * Normalizes text for search matching, for Latin and Arabic text alike:
 * lowercased, Arabic diacritics (harakat) and tatweel removed, the alef
 * forms (أ إ آ) folded to ا, ى folded to ي, and whitespace collapsed.
 * This makes "أخبار" find "اخبار", and "CAFÉ" find "café" text regardless
 * of the case it was typed in.
 */
fun normalizeSearchText(text: String): String {
    val sb = StringBuilder(text.length)
    for (ch in text) {
        when (ch) {
            in '\u064B'..'\u0652', '\u0670', '\u0640' -> Unit // diacritics and tatweel: drop
            'أ', 'إ', 'آ' -> sb.append('ا')
            'ى' -> sb.append('ي')
            else -> sb.append(ch)
        }
    }
    return sb.toString().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}

/**
 * True when every word of [query] appears in at least one of [fields]
 * (title, URL, …), after [normalizeSearchText] on both sides. An empty
 * query matches everything.
 */
fun textMatches(query: String, vararg fields: String): Boolean {
    val tokens = normalizeSearchText(query).split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    val haystack = fields.joinToString(" ") { normalizeSearchText(it) }
    return tokens.all { it in haystack }
}
