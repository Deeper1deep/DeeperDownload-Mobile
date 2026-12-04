package com.deeper.download.torrent

import java.net.URLDecoder
import java.security.MessageDigest

data class TorrentFileInfo(val path: String, val size: Long)

/** What a .torrent file or magnet link tells us before any download. Sizes are -1 when only a magnet is known. */
data class TorrentMeta(
    val infoHash: String,
    val name: String,
    val totalBytes: Long,
    val files: List<TorrentFileInfo>,
    val trackers: List<String>,
    val pieceLength: Long = 0,
    val pieceCount: Int = 0,
)

object TorrentParser {
    private const val MAX_FILE_BYTES = 8 * 1024 * 1024

    fun isMagnet(text: String) = text.trim().startsWith("magnet:?", ignoreCase = true)

    /** Reads a magnet link. Returns null when it has no valid BitTorrent info hash. */
    fun parseMagnet(link: String): TorrentMeta? {
        val text = link.trim()
        if (!isMagnet(text)) return null
        var hash: String? = null
        var name: String? = null
        val trackers = ArrayList<String>()
        text.substringAfter('?').split('&').forEach { part ->
            val key = part.substringBefore('=').lowercase()
            val value = runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            when (key) {
                "xt" -> if (value.startsWith("urn:btih:", ignoreCase = true) && hash == null) hash = normalizeHash(value.substring(9))
                "dn" -> if (name == null) name = value.ifBlank { null }
                "tr" -> if (value.startsWith("http", true) || value.startsWith("udp:", true)) trackers += value
            }
        }
        val h = hash ?: return null
        return TorrentMeta(h, name ?: h, -1, emptyList(), trackers.distinct())
    }

    /** Accepts 40 hex characters or 32 base32 characters; returns lowercase hex or null. */
    fun normalizeHash(raw: String): String? {
        val s = raw.trim()
        if (s.length == 40 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return s.lowercase()
        if (s.length == 32) {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            var bits = 0
            var value = 0
            val out = StringBuilder()
            for (ch in s.uppercase()) {
                val idx = alphabet.indexOf(ch)
                if (idx < 0) return null
                value = (value shl 5) or idx
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    out.append("%02x".format((value shr bits) and 0xFF))
                }
            }
            return out.toString().takeIf { it.length == 40 }
        }
        return null
    }

    /** Reads a .torrent file. Returns null when the file is not a valid torrent. */
    fun parseFile(data: ByteArray): TorrentMeta? {
        if (data.isEmpty() || data.size > MAX_FILE_BYTES) return null
        return try {
            val result = Bencode.decodeTorrent(data)
            val infoBytes = result.infoBytes ?: return null
            @Suppress("UNCHECKED_CAST")
            val info = result.root["info"] as? Map<String, Any> ?: return null
            val name = (info["name.utf-8"] ?: info["name"]).asText() ?: return null
            val files = ArrayList<TorrentFileInfo>()
            val list = info["files"] as? List<*>
            if (list != null) {
                for (entry in list) {
                    val m = entry as? Map<*, *> ?: return null
                    val size = m["length"] as? Long ?: return null
                    val parts = (m["path.utf-8"] ?: m["path"]) as? List<*> ?: return null
                    val path = parts.mapNotNull { it.asText() }.joinToString("/")
                    if (path.isEmpty() || size < 0) return null
                    files += TorrentFileInfo(path, size)
                }
            } else {
                val len = info["length"] as? Long ?: return null
                files += TorrentFileInfo(name, len)
            }
            val pieceLength = info["piece length"] as? Long ?: 0L
            val pieces = (info["pieces"] as? ByteArray)?.size?.div(20) ?: 0
            val trackers = LinkedHashSet<String>()
            result.root["announce"].asText()?.let { trackers += it }
            (result.root["announce-list"] as? List<*>)?.forEach { tier ->
                (tier as? List<*>)?.forEach { t -> t.asText()?.let { trackers += it } }
            }
            val hash = MessageDigest.getInstance("SHA-1").digest(infoBytes).joinToString("") { "%02x".format(it) }
            TorrentMeta(hash, name, files.sumOf { it.size }, files, trackers.toList(), pieceLength, pieces)
        } catch (e: BencodeException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun Any?.asText(): String? = (this as? ByteArray)?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
}
