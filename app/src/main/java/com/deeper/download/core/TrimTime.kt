package com.deeper.download.core

/** Parses a time the user typed ("90", "1:30", "1:02:03", "1:30.5") into milliseconds; null when it is not a time. */
fun parseTrimTime(raw: String): Long? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val parts = text.split(':')
    if (parts.size > 3) return null
    var seconds = 0.0
    for ((i, part) in parts.withIndex()) {
        if (part.isEmpty() || !part.all { it.isDigit() || it == '.' } || part.count { it == '.' } > 1) return null
        // Only the last part (seconds) may have a fraction.
        if (i < parts.lastIndex && part.contains('.')) return null
        val value = part.toDoubleOrNull() ?: return null
        seconds = seconds * 60 + value
    }
    return Math.round(seconds * 1000)
}

/** Formats [ms] as m:ss or h:mm:ss for display. */
fun formatTrimTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Result of checking the start/end boxes: both blank means no trim. */
sealed interface TrimInput {
    data object None : TrimInput
    data class Range(val startMs: Long, val endMs: Long) : TrimInput
    data object Invalid : TrimInput
}

/** Start blank = from the beginning, end blank = to the end. The end must come after the start. */
fun checkTrimInput(startText: String, endText: String): TrimInput {
    if (startText.isBlank() && endText.isBlank()) return TrimInput.None
    val start = if (startText.isBlank()) 0L else parseTrimTime(startText) ?: return TrimInput.Invalid
    val end = if (endText.isBlank()) 0L else parseTrimTime(endText) ?: return TrimInput.Invalid
    if (end != 0L && end <= start) return TrimInput.Invalid
    if (start == 0L && end == 0L) return TrimInput.None
    return TrimInput.Range(start, end)
}
