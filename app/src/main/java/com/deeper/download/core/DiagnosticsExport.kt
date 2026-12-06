package com.deeper.download.core

/** One block of the browser diagnostics report. */
data class DiagSection(val title: String, val rows: List<Pair<String, String>>)

/**
 * A page address reduced to what is safe to show in a report: scheme and host only. Paths, queries and
 * fragments (which can hold tokens or personal data) are dropped.
 */
fun redactUrl(url: String?): String {
    if (url.isNullOrBlank()) return ""
    val scheme = url.substringBefore("://", "")
    if (scheme.isEmpty() || !url.contains("://")) return ""
    val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@')
    return "$scheme://$host"
}

/**
 * The text a user can share. It is built only from the sections handed in; callers must pass settings,
 * counts and versions, never cookies, passwords, tokens, page content or anything from private tabs.
 */
fun buildDiagnosticsReport(sections: List<DiagSection>, generatedAt: String): String = buildString {
    appendLine("Deeper browser diagnostics")
    appendLine("Generated: $generatedAt")
    appendLine("This report has no passwords, cookies, tokens or private-tab data. Addresses show the site only.")
    sections.forEach { s ->
        appendLine()
        appendLine("== ${s.title} ==")
        s.rows.forEach { (k, v) -> appendLine("$k: ${v.replace('\n', ' ')}") }
    }
}
