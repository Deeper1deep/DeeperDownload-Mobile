package com.deeper.download.core

/** Thrown when [MiniJson] cannot parse its input. */
class MiniJsonException(message: String) : Exception(message)

/**
 * A small, dependency-free JSON parser — the pieces of org.json the app
 * needs, without org.json: the copy in the Android jar is a stub that
 * throws in JVM unit tests, so pure logic that parses JSON (yt-dlp
 * output, the update manifest) goes through this instead.
 *
 * Values come out as: `Map<String, Any?>` for objects, `List<Any?>` for
 * arrays, [String], [Long] for whole numbers, [Double] for numbers with a
 * fraction or exponent, [Boolean], and null.
 */
object MiniJson {

    /** Parses [text] as one JSON value; trailing content is an error. Throws [MiniJsonException]. */
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw MiniJsonException("trailing content at ${parser.pos}")
        return value
    }

    /** Parses [text] as a JSON object, or returns null when it is not one. */
    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?>? =
        runCatching { parse(text) as? Map<String, Any?> }.getOrNull()

    private class Parser(private val text: String) {
        var pos = 0

        fun atEnd() = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\r\n") pos++
        }

        private fun fail(message: String): Nothing = throw MiniJsonException("$message at $pos")

        fun value(): Any? {
            skipWhitespace()
            if (atEnd()) fail("unexpected end of input")
            return when (text[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.regionMatches(pos, word, 0, word.length)) fail("bad literal")
            pos += word.length
            return value
        }

        private fun obj(): Map<String, Any?> {
            pos++ // '{'
            val out = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == '}') {
                pos++
                return out
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || text[pos] != '"') fail("expected an object key")
                val key = string()
                skipWhitespace()
                if (atEnd() || text[pos] != ':') fail("expected ':'")
                pos++
                out[key] = value()
                skipWhitespace()
                if (atEnd()) fail("unterminated object")
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return out
                    }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun arr(): List<Any?> {
            pos++ // '['
            val out = ArrayList<Any?>()
            skipWhitespace()
            if (!atEnd() && text[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                out.add(value())
                skipWhitespace()
                if (atEnd()) fail("unterminated array")
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return out
                    }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail("unterminated string")
                val ch = text[pos]
                when (ch) {
                    '"' -> {
                        pos++
                        return sb.toString()
                    }
                    '\\' -> {
                        pos++
                        if (atEnd()) fail("unterminated escape")
                        when (val esc = text[pos]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 >= text.length) fail("bad unicode escape")
                                val hex = text.substring(pos + 1, pos + 5)
                                val code = hex.toIntOrNull(16) ?: fail("bad unicode escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("bad escape '\\$esc'")
                        }
                        pos++
                    }
                    else -> {
                        sb.append(ch)
                        pos++
                    }
                }
            }
        }

        private fun number(): Any {
            val start = pos
            if (!atEnd() && text[pos] == '-') pos++
            while (!atEnd() && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            val raw = text.substring(start, pos)
            if (raw.isEmpty() || raw == "-") fail("bad number")
            return if (raw.any { it == '.' || it == 'e' || it == 'E' }) {
                raw.toDoubleOrNull() ?: fail("bad number '$raw'")
            } else {
                raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: fail("bad number '$raw'")
            }
        }
    }
}

/** String field of a parsed JSON object, or null. */
fun Map<String, Any?>.jstr(key: String): String? = this[key] as? String

/** Numeric field of a parsed JSON object as a Double, or null. */
fun Map<String, Any?>.jnum(key: String): Double? = (this[key] as? Number)?.toDouble()

/** Numeric field of a parsed JSON object as a Long, or null. */
fun Map<String, Any?>.jlong(key: String): Long? = (this[key] as? Number)?.toLong()

/** Object field of a parsed JSON object, or null. */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.jobj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

/** Array field of a parsed JSON object, or null. */
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.jarr(key: String): List<Any?>? = this[key] as? List<Any?>

/** This value as a JSON object, or null. */
@Suppress("UNCHECKED_CAST")
fun Any?.jobjOrNull(): Map<String, Any?>? = this as? Map<String, Any?>
