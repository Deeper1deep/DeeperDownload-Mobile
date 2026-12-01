package com.deeper.download.core

/** A parsed `Content-Range: bytes start-end/total` header. [total] is null when the server sends `*`. */
data class ContentRange(val start: Long, val end: Long, val total: Long?) {
    companion object {
        private val RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        private val UNSATISFIED = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)

        fun parse(header: String?): ContentRange? {
            if (header == null) return null
            RANGE.find(header)?.let { m ->
                val start = m.groupValues[1].toLongOrNull() ?: return null
                val end = m.groupValues[2].toLongOrNull() ?: return null
                return ContentRange(start, end, m.groupValues[3].toLongOrNull())
            }
            return null
        }

        /** Size reported by a "bytes star-slash-total" header, as sent with a 416 answer. */
        fun parseUnsatisfiedTotal(header: String?): Long? =
            header?.let { UNSATISFIED.find(it)?.groupValues?.get(1)?.toLongOrNull() }
    }
}
