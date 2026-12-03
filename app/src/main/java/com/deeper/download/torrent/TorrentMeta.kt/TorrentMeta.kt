package com.deeper.download.torrent
 
import java.security.MessageDigest
 
/** One file inside a torrent. [path] uses '/' between folders and is relative to the torrent's name. */
data class TorrentFile(val path: String, val size: Long)
 
/**
 * What the app shows before a download starts: name, files, sizes and the info-hash. Read straight
 * from the bytes of a `.torrent` file. The torrent library does the real downloading; this exists so
 * the file list can be shown (and tested) without it.
 *
 * Only BitTorrent v1 and hybrid torrents are supported, because the info-hash here is the v1 SHA-1.
 * Padding files (BEP 47) are left out of [files] and [totalSize], since they are never user data.
 */
data class TorrentMeta(
    val infoHash: String,
    val name: String,
    val files: List<TorrentFile>,
    val totalSize: Long,
    val pieceLength: Long,
    val trackers: List<String>,
    val webSeeds: List<String>,
    val isPrivate: Boolean,
    /** True when the torrent has a `files` list, so everything lives inside a folder called [name]. */
    val isMultiFile: Boolean,
) {
    companion object {
        /** Largest `.torrent` file read. Real ones are well below this. */
        const val MAX_BYTES = 10 * 1024 * 1024
 
        /** Throws [TorrentFormatException] when the data is not a usable v1 torrent. */
        fun parse(data: ByteArray): TorrentMeta {
            if (data.isEmpty() || data.size > MAX_BYTES) throw TorrentFormatException("Torrent file has an unusable size")
            try {
                return read(data)
            } catch (e: BencodeException) {
                throw TorrentFormatException("Not a valid torrent file: ${e.message}")
            } catch (e: ArithmeticException) {
                throw TorrentFormatException("Torrent sizes are out of range")
            }
        }
 
        private fun read(data: ByteArray): TorrentMeta {
            val root = Bencode.decode(data) as? BDict ?: throw TorrentFormatException("Torrent file is not a dictionary")
            val info = root.entries["info"] as? BDict ?: throw TorrentFormatException("Torrent has no info section")
            val span = root.spans.getValue("info")
 
            val pieceLength = (info.entries["piece length"] as? BInt)?.value ?: 0L
            if (pieceLength <= 0) throw TorrentFormatException("Torrent has no valid piece length")
            val pieces = info.entries["pieces"] as? BBytes
                ?: throw TorrentFormatException("Only BitTorrent v1 and hybrid torrents are supported")
            if (pieces.bytes.isEmpty() || pieces.bytes.size % 20 != 0) throw TorrentFormatException("Torrent piece list is damaged")
 
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(data, span.start, span.end - span.start)
            val infoHash = digest.digest().toHex()
 
            val name = cleanName(text(info, "name.utf-8") ?: text(info, "name"), infoHash)
            val files = readFiles(info, name)
            var total = 0L
            for (f in files) total = Math.addExact(total, f.size)
 
            return TorrentMeta(
                infoHash = infoHash,
                name = name,
                files = files,
                totalSize = total,
                pieceLength = pieceLength,
                trackers = readTrackers(root),
                webSeeds = readWebSeeds(root),
                isPrivate = (info.entries["private"] as? BInt)?.value == 1L,
                isMultiFile = info.entries["files"] != null,
            )
        }
 
        private fun text(dict: BDict, key: String): String? = (dict.entries[key] as? BBytes)?.text()
 
        private fun cleanName(raw: String?, infoHash: String): String {
            val cleaned = cleanPart(raw ?: "").trim()
            return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "torrent-" + infoHash.take(8) else cleaned
        }
 
        /** Folder separators and control characters can never survive inside one path part. */
        private fun cleanPart(part: String): String =
            part.map { if (it == '/' || it == '\\' || it.code < 32 || it.code == 127) '_' else it }.joinToString("")
 
        private fun readFiles(info: BDict, name: String): List<TorrentFile> {
            val list = info.entries["files"]
            if (list == null) {
                val length = (info.entries["length"] as? BInt)?.value
                if (length == null || length < 0) throw TorrentFormatException("Torrent has no files")
                return listOf(TorrentFile(name, length))
            }
            if (list !is BList || list.items.isEmpty()) throw TorrentFormatException("Torrent file list is damaged")
            val out = ArrayList<TorrentFile>()
            for (item in list.items) {
                val d = item as? BDict ?: throw TorrentFormatException("Torrent file entry is damaged")
                val length = (d.entries["length"] as? BInt)?.value
                if (length == null || length < 0) throw TorrentFormatException("Torrent file entry has no size")
                val attr = text(d, "attr") ?: ""
                if ('p' in attr) continue // padding file
                val parts = (d.entries["path.utf-8"] ?: d.entries["path"]) as? BList
                    ?: throw TorrentFormatException("Torrent file entry has no path")
                if (parts.items.isEmpty()) throw TorrentFormatException("Torrent file entry has an empty path")
                val clean = parts.items.map { p ->
                    val raw = (p as? BBytes)?.text() ?: throw TorrentFormatException("Torrent file path is damaged")
                    val part = cleanPart(raw)
                    // A '..' or empty part would let a file escape its folder, so the whole torrent is refused.
                    if (part.isBlank() || part == "." || part == "..") throw TorrentFormatException("Torrent contains an unsafe file path")
                    part
                }
                out += TorrentFile(clean.joinToString("/"), length)
            }
            if (out.isEmpty()) throw TorrentFormatException("Torrent has no files")
            return out
        }
 
        private fun readTrackers(root: BDict): List<String> {
            val found = LinkedHashSet<String>()
            (root.entries["announce"] as? BBytes)?.let { validTracker(it.text())?.let(found::add) }
            val tiers = root.entries["announce-list"] as? BList
            if (tiers != null) {
                for (tier in tiers.items) {
                    val urls = (tier as? BList)?.items ?: continue
                    for (u in urls) (u as? BBytes)?.let { validTracker(it.text())?.let(found::add) }
                }
            }
            return found.toList()
        }
 
        private fun readWebSeeds(root: BDict): List<String> {
            val found = LinkedHashSet<String>()
            fun add(v: BValue) {
                val t = (v as? BBytes)?.text()?.trim() ?: return
                val ok = t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)
                if (ok && t.none { it.isWhitespace() }) found += t
            }
            when (val v = root.entries["url-list"]) {
                is BBytes -> add(v)
                is BList -> v.items.forEach(::add)
                else -> {}
            }
            return found.toList()
        }
    }
}
 
class TorrentFormatException(message: String) : Exception(message)
 
