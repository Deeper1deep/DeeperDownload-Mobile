package com.deeper.download.torrent
 
import java.io.ByteArrayOutputStream
 
/**
 * A parsed `magnet:` link. Only what the app needs is kept: the BitTorrent v1 info-hash, the
 * suggested name (`dn`), tracker addresses (`tr`) and direct peers (`x.pe`).
 *
 * Parsing is done by hand on purpose: it must give the same answer in a plain JVM unit test and on
 * the device, and `android.net.Uri` does not exist in the first.
 */
data class MagnetLink(
    /** 40 lowercase hex characters (20 bytes). */
    val infoHash: String,
    val displayName: String?,
    val trackers: List<String>,
    /** `host:port`, with an IPv6 host kept inside square brackets. */
    val peers: List<String>,
) {
    companion object {
        private const val SCHEME = "magnet:?"
        private const val URN_PREFIX = "urn:btih:"
        private const val MAX_LENGTH = 16 * 1024
        private const val MAX_LIST = 64
 
        private val KEY_XT = Regex("^xt(\\.\\d+)?$")
        private val KEY_DN = Regex("^dn(\\.\\d+)?$")
        private val KEY_TR = Regex("^tr(\\.\\d+)?$")
        private val KEY_PE = Regex("^x\\.pe(\\.\\d+)?$")
 
        /** True when the text is meant to be a magnet link, even if it turns out to be broken. */
        fun looksLikeMagnet(text: String): Boolean = text.trimStart().startsWith("magnet:", ignoreCase = true)
 
        /** Returns null when the text is not a usable magnet link (for example it has no info-hash). */
        fun parse(raw: String): MagnetLink? {
            val text = raw.trim()
            if (text.length > MAX_LENGTH) return null
            if (!text.startsWith(SCHEME, ignoreCase = true)) return null
            val query = text.substring(SCHEME.length).substringBefore('#')
 
            var hash: String? = null
            var name: String? = null
            val trackers = LinkedHashSet<String>()
            val peers = LinkedHashSet<String>()
 
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = percentDecode(pair.substring(0, eq)).lowercase()
                val value = percentDecode(pair.substring(eq + 1))
                when {
                    KEY_XT.matches(key) -> if (hash == null) hash = hashFromUrn(value)
                    KEY_DN.matches(key) -> if (name == null) name = value.trim().takeIf { it.isNotEmpty() }
                    KEY_TR.matches(key) -> if (trackers.size < MAX_LIST) validTracker(value)?.let { trackers += it }
                    KEY_PE.matches(key) -> if (peers.size < MAX_LIST) validPeer(value)?.let { peers += it }
                }
            }
            val found = hash ?: return null
            return MagnetLink(found, name, trackers.toList(), peers.toList())
        }
 
        /** `urn:btih:` followed by 40 hex characters or 32 base32 characters. Other urn kinds (v2) give null. */
        private fun hashFromUrn(value: String): String? {
            val v = value.trim()
            if (!v.startsWith(URN_PREFIX, ignoreCase = true)) return null
            val h = v.substring(URN_PREFIX.length)
            return when (h.length) {
                40 -> if (h.all { Character.digit(it, 16) >= 0 && it.code < 128 }) h.lowercase() else null
                32 -> Base32.decode(h)?.toHex()
                else -> null
            }
        }
 
        private fun validPeer(value: String): String? {
            val v = value.trim()
            val bracketed = v.startsWith("[")
            val host: String
            val portText: String
            if (bracketed) {
                val close = v.indexOf("]:")
                if (close < 2) return null
                host = v.substring(1, close)
                portText = v.substring(close + 2)
                if (!host.contains(':') || !host.all { it in "0123456789abcdefABCDEF:." }) return null
            } else {
                val colon = v.lastIndexOf(':')
                if (colon <= 0) return null
                host = v.substring(0, colon)
                portText = v.substring(colon + 1)
                if (host.contains(':') || host.any { it.isWhitespace() || it == '/' }) return null
            }
            if (portText.isEmpty() || portText.length > 5 || !portText.all { it in '0'..'9' }) return null
            val port = portText.toInt()
            if (port !in 1..65535) return null
            return if (bracketed) "[$host]:$port" else "$host:$port"
        }
    }
}
 
private val TRACKER_SCHEMES = setOf("http", "https", "udp", "ws", "wss")
 
/** A tracker address the torrent library can use, or null. Shared with the `.torrent` reader. */
internal fun validTracker(value: String): String? {
    val v = value.trim()
    val sep = v.indexOf("://")
    if (sep <= 0) return null
    if (v.substring(0, sep).lowercase() !in TRACKER_SCHEMES) return null
    val rest = v.substring(sep + 3)
    if (rest.isEmpty() || rest.any { it.isWhitespace() }) return null
    val host = rest.substringBefore('/').substringBefore('?')
    if (host.isEmpty() || host.startsWith(':')) return null
    return v
}
 
internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val n = b.toInt() and 0xFF
        sb.append(digits[n shr 4]).append(digits[n and 0x0F])
    }
    return sb.toString()
}
 
/** Decodes %XX bytes as UTF-8 and `+` as a space. A broken % sequence is kept as typed. */
private fun percentDecode(s: String): String {
    if (s.indexOf('%') < 0 && s.indexOf('+') < 0) return s
    val out = ByteArrayOutputStream(s.length)
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        if (ch == '%' && i + 2 < s.length) {
            val hi = Character.digit(s[i + 1], 16)
            val lo = Character.digit(s[i + 2], 16)
            if (hi >= 0 && lo >= 0) {
                out.write(hi * 16 + lo)
                i += 3
                continue
            }
        }
        if (ch == '+') {
            out.write(' '.code)
            i++
            continue
        }
        val cp = s.codePointAt(i)
        out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
        i += Character.charCount(cp)
    }
    return String(out.toByteArray(), Charsets.UTF_8)
}
 
/** RFC 4648 base32 (A-Z, 2-7), no padding. Magnet links use it for the 20-byte info-hash. */
private object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
 
    fun decode(text: String): ByteArray? {
        var buffer = 0
        var bits = 0
        val out = ByteArrayOutputStream(text.length * 5 / 8)
        for (c in text.uppercase()) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = ((buffer shl 5) or v) and 0xFFFF
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
 
