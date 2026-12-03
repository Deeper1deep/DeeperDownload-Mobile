package com.deeper.download.core

/**
 * The diagnostics log's pure core: a fixed-size ring buffer of app
 * errors and notable events, with redaction applied to every message
 * before it is stored. The log is local and private — it is only ever
 * read by the user on the Diagnostics screen (copy/share are explicit
 * user actions); nothing is sent anywhere automatically.
 */

data class DiagnosticEntry(val atMs: Long, val tag: String, val message: String)

const val DIAGNOSTICS_CAPACITY = 200
const val DIAGNOSTIC_MESSAGE_MAX = 500
const val DIAGNOSTIC_TAG_MAX = 40

/**
 * Redacts a diagnostics message:
 * - URL query strings and fragments are dropped (they carry tokens and
 *   signed parameters), keeping scheme, host and path.
 * - `key=value`-style secrets (token, key, password, secret, auth,
 *   session, cookie, signature) have their values replaced.
 * - `Bearer …` credentials are replaced.
 * - Long hex/base64-looking runs (32+ chars) are replaced — they are
 *   almost always hashes, tokens or keys, never useful prose.
 */
fun redactDiagnosticText(text: String): String {
    var out = text
    out = URL_WITH_QUERY.replace(out) { m -> m.groupValues[1] + "…" }
    out = BEARER.replace(out, "Bearer <redacted>")
    out = SECRET_PAIR.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + "<redacted>" }
    out = LONG_TOKEN.replace(out, "<redacted>")
    return out
}

private val URL_WITH_QUERY = Regex("""(https?://[^\s?#]+)[?#][^\s]*""")
private val BEARER = Regex("""Bearer\s+[A-Za-z0-9._~+/=-]+""", RegexOption.IGNORE_CASE)
private val SECRET_PAIR = Regex("""\b(token|api[-_]?key|apikey|password|passwd|secret|auth|session|cookie|signature|sig)(=|:\s*|\":\s*\")([^\s&,}\"]+)""", RegexOption.IGNORE_CASE)
private val LONG_TOKEN = Regex("""[A-Za-z0-9+/=_-]{32,}""")

/** Keeps a message within [DIAGNOSTIC_MESSAGE_MAX], cutting on a clean suffix. */
fun truncateDiagnosticMessage(text: String): String =
    if (text.length <= DIAGNOSTIC_MESSAGE_MAX) text else text.take(DIAGNOSTIC_MESSAGE_MAX - 1) + "…"

/** A bounded oldest-first buffer: adding past capacity drops the oldest entries. */
class DiagnosticsBuffer(val capacity: Int = DIAGNOSTICS_CAPACITY) {
    private val items = ArrayDeque<DiagnosticEntry>()

    val size: Int get() = items.size

    /** Stores [message] redacted and truncated, under a bounded [tag]. */
    fun add(atMs: Long, tag: String, message: String) {
        val cleanTag = tag.take(DIAGNOSTIC_TAG_MAX).ifBlank { "app" }
        items.addLast(DiagnosticEntry(atMs, cleanTag, truncateDiagnosticMessage(redactDiagnosticText(message))))
        while (items.size > capacity) items.removeFirst()
    }

    /** A snapshot, oldest first. */
    fun entries(): List<DiagnosticEntry> = items.toList()

    fun clear() = items.clear()

    /** The whole log as plain text, oldest first: `time tag message` per line. */
    fun format(formatTime: (Long) -> String): String =
        items.joinToString("\n") { "${formatTime(it.atMs)} ${it.tag} ${it.message}" }

    companion object {
        /** Rebuilds a buffer from stored lines (the platform store's format), tolerating bad lines. */
        fun restore(lines: List<String>, capacity: Int = DIAGNOSTICS_CAPACITY): DiagnosticsBuffer {
            val buffer = DiagnosticsBuffer(capacity)
            for (line in lines) {
                val parts = line.split('|', limit = 3)
                if (parts.size < 3) continue
                val at = parts[0].toLongOrNull() ?: continue
                // Stored lines are already redacted; add() re-checks cheaply and keeps the cap.
                buffer.add(at, parts[1], parts[2])
            }
            return buffer
        }
    }
}

/** One stored line for an entry: `atMs|tag|message` with separators and newlines flattened. */
fun DiagnosticEntry.toStoredLine(): String =
    "$atMs|${tag.replace('|', ' ').replace('\n', ' ')}|${message.replace('|', '/').replace('\n', ' ')}"
