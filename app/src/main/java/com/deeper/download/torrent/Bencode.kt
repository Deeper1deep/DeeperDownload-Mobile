package com.deeper.download.torrent

import java.io.ByteArrayOutputStream

class BencodeException(message: String) : Exception(message)

/** Decoded top-level dictionary plus the exact bytes of its "info" entry (needed for the info hash). */
class BencodeResult(val root: Map<String, Any>, val infoBytes: ByteArray?)

/** Minimal bencode reader for .torrent files. Values are Long, ByteArray, List<Any> or Map<String, Any>. */
object Bencode {
    private const val MAX_DEPTH = 32

    fun decodeTorrent(data: ByteArray): BencodeResult {
        val r = Reader(data)
        val root = r.read(0) as? Map<*, *> ?: throw BencodeException("not a dictionary")
        @Suppress("UNCHECKED_CAST")
        return BencodeResult(root as Map<String, Any>, r.infoSpan?.let { data.copyOfRange(it.first, it.second) })
    }

    private class Reader(val d: ByteArray) {
        var pos = 0
        var infoSpan: Pair<Int, Int>? = null

        fun read(depth: Int): Any {
            if (depth > MAX_DEPTH) throw BencodeException("too deep")
            if (pos >= d.size) throw BencodeException("unexpected end")
            return when (val ch = d[pos].toInt().toChar()) {
                'i' -> {
                    pos++
                    val end = indexOf('e')
                    val n = String(d, pos, end - pos, Charsets.US_ASCII).toLongOrNull() ?: throw BencodeException("bad integer")
                    pos = end + 1
                    n
                }
                'l' -> {
                    pos++
                    val list = ArrayList<Any>()
                    while (peek() != 'e') list += read(depth + 1)
                    pos++
                    list
                }
                'd' -> {
                    pos++
                    val map = LinkedHashMap<String, Any>()
                    while (peek() != 'e') {
                        val key = String(readBytes(), Charsets.UTF_8)
                        val start = pos
                        val value = read(depth + 1)
                        if (depth == 0 && key == "info") infoSpan = start to pos
                        map[key] = value
                    }
                    pos++
                    map
                }
                in '0'..'9' -> readBytes()
                else -> throw BencodeException("unexpected '$ch'")
            }
        }

        fun peek(): Char {
            if (pos >= d.size) throw BencodeException("unexpected end")
            return d[pos].toInt().toChar()
        }

        fun indexOf(c: Char): Int {
            var i = pos
            while (i < d.size && d[i].toInt().toChar() != c) i++
            if (i >= d.size) throw BencodeException("unexpected end")
            return i
        }

        fun readBytes(): ByteArray {
            val colon = indexOf(':')
            val len = String(d, pos, colon - pos, Charsets.US_ASCII).toIntOrNull() ?: throw BencodeException("bad length")
            if (len < 0 || colon + 1 + len > d.size) throw BencodeException("bad length")
            val out = d.copyOfRange(colon + 1, colon + 1 + len)
            pos = colon + 1 + len
            return out
        }
    }

    /** Encodes only what tests need (ints, strings, lists, dicts) so fixtures can be built in code. */
    fun encode(value: Any): ByteArray {
        val out = ByteArrayOutputStream()
        fun put(v: Any) {
            when (v) {
                is Long -> out.write("i${v}e".toByteArray())
                is Int -> out.write("i${v}e".toByteArray())
                is String -> put(v.toByteArray(Charsets.UTF_8))
                is ByteArray -> { out.write("${v.size}:".toByteArray()); out.write(v) }
                is List<*> -> { out.write('l'.code); v.forEach { put(it!!) }; out.write('e'.code) }
                is Map<*, *> -> {
                    out.write('d'.code)
                    v.entries.sortedBy { it.key as String }.forEach { put(it.key as String); put(it.value!!) }
                    out.write('e'.code)
                }
                else -> throw IllegalArgumentException("unsupported")
            }
        }
        put(value)
        return out.toByteArray()
    }
}
