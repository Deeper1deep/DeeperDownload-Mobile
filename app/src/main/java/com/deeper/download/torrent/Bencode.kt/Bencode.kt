package com.deeper.download.torrent
 
/** A decoded bencode value (the format used inside `.torrent` files). */
sealed interface BValue
 
class BInt(val value: Long) : BValue
 
class BBytes(val bytes: ByteArray) : BValue {
    fun text(): String = String(bytes, Charsets.UTF_8)
}
 
class BList(val items: List<BValue>) : BValue
 
/** Byte range of a value inside the source data: [start, end). */
class Span(val start: Int, val end: Int)
 
/**
 * A dictionary. [spans] remembers where each value sat in the original bytes, because the
 * info-hash of a torrent is the SHA-1 of the exact bytes of its `info` value.
 */
class BDict(val entries: Map<String, BValue>, val spans: Map<String, Span>) : BValue
 
class BencodeException(message: String) : Exception(message)
 
object Bencode {
    private const val MAX_DEPTH = 64
 
    /** Decodes exactly one value that fills the whole input. Throws [BencodeException] otherwise. */
    fun decode(data: ByteArray): BValue {
        val decoder = Decoder(data)
        val value = decoder.value(0)
        if (decoder.pos != data.size) throw BencodeException("Extra data after the end of the value")
        return value
    }
 
    private class Decoder(val data: ByteArray) {
        var pos = 0
 
        private fun isDigit(b: Byte) = b.toInt() in 0x30..0x39
 
        private fun at(c: Char): Boolean = pos < data.size && data[pos].toInt() == c.code
 
        fun value(depth: Int): BValue {
            if (depth > MAX_DEPTH) throw BencodeException("Nested too deeply")
            if (pos >= data.size) throw BencodeException("Unexpected end of data")
            val c = (data[pos].toInt() and 0xFF).toChar()
            return when {
                c == 'i' -> integer()
                c == 'l' -> list(depth)
                c == 'd' -> dict(depth)
                c in '0'..'9' -> BBytes(byteString())
                else -> throw BencodeException("Unexpected byte at position $pos")
            }
        }
 
        private fun integer(): BInt {
            pos++ // 'i'
            val start = pos
            if (at('-')) pos++
            val digitsStart = pos
            while (pos < data.size && isDigit(data[pos])) pos++
            val digits = pos - digitsStart
            if (digits == 0 || digits > 18) throw BencodeException("Bad integer at position $start")
            if (!at('e')) throw BencodeException("Integer is not closed at position $pos")
            if (data[digitsStart].toInt() == '0'.code && digits > 1) throw BencodeException("Integer has a leading zero")
            val text = String(data, start, pos - start, Charsets.US_ASCII)
            if (text == "-0") throw BencodeException("Negative zero")
            pos++ // 'e'
            return BInt(text.toLong())
        }
 
        private fun byteString(): ByteArray {
            val start = pos
            while (pos < data.size && isDigit(data[pos])) pos++
            val digits = pos - start
            if (digits == 0 || digits > 10) throw BencodeException("Bad string length at position $start")
            if (!at(':')) throw BencodeException("Missing ':' at position $pos")
            if (data[start].toInt() == '0'.code && digits > 1) throw BencodeException("String length has a leading zero")
            val length = String(data, start, digits, Charsets.US_ASCII).toLong()
            pos++ // ':'
            if (length > (data.size - pos).toLong()) throw BencodeException("String runs past the end of the data")
            val n = length.toInt()
            val out = data.copyOfRange(pos, pos + n)
            pos += n
            return out
        }
 
        private fun list(depth: Int): BList {
            pos++ // 'l'
            val items = ArrayList<BValue>()
            while (true) {
                if (pos >= data.size) throw BencodeException("List is not closed")
                if (at('e')) break
                items += value(depth + 1)
            }
            pos++ // 'e'
            return BList(items)
        }
 
        private fun dict(depth: Int): BDict {
            pos++ // 'd'
            val entries = LinkedHashMap<String, BValue>()
            val spans = HashMap<String, Span>()
            while (true) {
                if (pos >= data.size) throw BencodeException("Dictionary is not closed")
                if (at('e')) break
                if (!isDigit(data[pos])) throw BencodeException("Dictionary key is not a string at position $pos")
                val key = String(byteString(), Charsets.UTF_8)
                val valueStart = pos
                val v = value(depth + 1)
                entries[key] = v
                spans[key] = Span(valueStart, pos)
            }
            pos++ // 'e'
            return BDict(entries, spans)
        }
    }
}
 
