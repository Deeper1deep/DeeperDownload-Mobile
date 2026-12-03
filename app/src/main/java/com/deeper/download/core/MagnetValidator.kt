package com.deeper.download.core

/**
 * Pure magnet-link validation for the UI: the Add sheet uses it to decide
 * that a pasted link is a torrent (and whether it is usable) before the
 * torrent engine ever sees it. The rules mirror what the engine's own
 * parser accepts: an `xt=urn:btih:` parameter whose hash is either
 * 40 hex characters or 32 base32 characters.
 */

/** True when the text is meant to be a magnet link, even a broken one. */
fun looksLikeMagnetLink(text: String): Boolean =
    text.trimStart().startsWith("magnet:", ignoreCase = true)

private val XT_KEY = Regex("^xt(\\.\\d+)?$")

/**
 * The info-hash of a valid magnet link, normalized to 40 lowercase hex
 * characters (a base32 hash is decoded), or null when the link is not a
 * usable BitTorrent v1 magnet.
 */
fun magnetInfoHash(text: String): String? {
    val t = text.trim()
    if (t.length > 16 * 1024) return null
    if (!t.startsWith("magnet:?", ignoreCase = true)) return null
    val query = t.substring("magnet:?".length).substringBefore('#')
    for (pair in query.split('&')) {
        val eq = pair.indexOf('=')
        if (eq <= 0) continue
        if (XT_KEY.matches(pair.substring(0, eq).lowercase())) {
            return hashFromBtih(pair.substring(eq + 1))
        }
    }
    return null
}

/** True when [text] is a magnet link the torrent engine can use. */
fun isValidMagnetLink(text: String): Boolean = magnetInfoHash(text) != null

private fun hashFromBtih(value: String): String? {
    val v = value.trim()
    if (!v.startsWith("urn:btih:", ignoreCase = true)) return null
    val h = v.substring("urn:btih:".length)
    return when (h.length) {
        40 -> if (h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) h.lowercase() else null
        32 -> base32ToHex(h)
        else -> null
    }
}

/** Decodes 32 base32 characters (RFC 4648, no padding) into 20 bytes shown as hex; null on a bad character. */
private fun base32ToHex(text: String): String? {
    var buffer = 0
    var bits = 0
    val out = StringBuilder(40)
    var byteCount = 0
    for (ch in text) {
        val value = when (ch) {
            in 'A'..'Z' -> ch - 'A'
            in 'a'..'z' -> ch - 'a'
            in '2'..'7' -> ch - '2' + 26
            else -> return null
        }
        buffer = (buffer shl 5) or value
        bits += 5
        if (bits >= 8) {
            bits -= 8
            val byte = (buffer shr bits) and 0xFF
            out.append(byte.toString(16).padStart(2, '0'))
            byteCount++
        }
    }
    return if (byteCount == 20) out.toString() else null
}
