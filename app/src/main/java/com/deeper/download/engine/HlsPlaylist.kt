package com.deeper.download.engine

import com.deeper.download.core.resolveUrl

/** One quality level of an HLS stream. */
data class HlsVariant(
    val url: String,
    /** Bits per second announced by the stream. */
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    /** True when the picture and the sound are two separate streams, which needs merging. */
    val separateAudio: Boolean,
) {
    val isAudioOnly: Boolean get() = height == 0 && width == 0

    /** `1080p`, `720p`... or the bitrate when the stream does not say its size. */
    val label: String
        get() = when {
            height > 0 -> "${height}p"
            else -> "${(bandwidth / 1000).coerceAtLeast(1)} kbps"
        }

    fun estimatedBytes(durationSeconds: Double): Long =
        if (bandwidth > 0 && durationSeconds > 0) (bandwidth / 8.0 * durationSeconds).toLong() else -1
}

data class HlsSegment(val url: String, val durationSeconds: Double)

sealed interface HlsPlaylist {
    /** A list of quality levels. */
    data class Master(
        val variants: List<HlsVariant>,
        /** Playlists of the separate audio tracks (EXT-X-MEDIA TYPE=AUDIO with a URI). */
        val audioUrls: List<String> = emptyList(),
    ) : HlsPlaylist

    /** The actual pieces of one quality level. */
    data class Media(
        val segments: List<HlsSegment>,
        val initSegmentUrl: String?,
        val encryption: Encryption,
        val keyUrl: String?,
        /** Hex initialisation vector from the playlist, or null to derive it from the segment number. */
        val ivHex: String?,
        val firstSequence: Long,
        /** False for live streams, which have no end to download to. */
        val ended: Boolean,
        /** Parts of a file (byte ranges) are not supported. */
        val usesByteRanges: Boolean,
        /** More than one key in the same playlist is not supported. */
        val keyChanges: Boolean,
    ) : HlsPlaylist {
        val durationSeconds: Double get() = segments.sumOf { it.durationSeconds }
        val supported: Boolean
            get() = ended && !usesByteRanges && !keyChanges && encryption != Encryption.UNSUPPORTED && segments.isNotEmpty()
    }

    enum class Encryption { NONE, AES_128, UNSUPPORTED }

    companion object {
        fun looksLikePlaylist(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")

        /** Reads a playlist. Returns null when the text is not an HLS playlist. */
        fun parse(text: String, baseUrl: String): HlsPlaylist? {
            if (!looksLikePlaylist(text)) return null
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            return if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) master(lines, baseUrl) else media(lines, baseUrl)
        }

        private val ATTR = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

        internal fun attributes(line: String): Map<String, String> {
            val body = line.substringAfter(':', "")
            return ATTR.findAll(body).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
        }

        private fun master(lines: List<String>, base: String): Master {
            val audioGroupsWithUri = HashSet<String>()
            for (line in lines) {
                if (line.startsWith("#EXT-X-MEDIA")) {
                    val a = attributes(line)
                    if (a["TYPE"] == "AUDIO" && !a["URI"].isNullOrEmpty()) a["GROUP-ID"]?.let { audioGroupsWithUri += it }
                }
            }
            val variants = ArrayList<HlsVariant>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val a = attributes(line)
                    var j = i + 1
                    while (j < lines.size && lines[j].startsWith("#")) j++
                    val uri = lines.getOrNull(j)?.let { resolveUrl(base, it) }
                    if (uri != null) {
                        val (w, h) = a["RESOLUTION"]?.split('x', 'X')?.let { parts ->
                            (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
                        } ?: (0 to 0)
                        val bandwidth = a["BANDWIDTH"]?.toLongOrNull() ?: a["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0L
                        val separate = a["AUDIO"]?.let { it in audioGroupsWithUri } ?: false
                        variants += HlsVariant(uri, bandwidth, w, h, separateAudio = separate && (h > 0))
                    }
                    i = j
                }
                i++
            }
            val distinct = variants.distinctBy { it.url }
                .sortedWith(compareByDescending<HlsVariant> { it.height }.thenByDescending { it.bandwidth })
            val audioUrls = lines.filter { it.startsWith("#EXT-X-MEDIA") }.mapNotNull { line ->
                val a = attributes(line)
                if (a["TYPE"] == "AUDIO") a["URI"]?.takeIf { it.isNotEmpty() }?.let { resolveUrl(base, it) } else null
            }.distinct()
            return Master(distinct, audioUrls)
        }

        private fun media(lines: List<String>, base: String): Media {
            val segments = ArrayList<HlsSegment>()
            var pendingDuration = 0.0
            var init: String? = null
            var keyUrl: String? = null
            var iv: String? = null
            var encryption = Encryption.NONE
            var keyChanges = false
            var ended = false
            var byteRanges = false
            var sequence = 0L
            var keySeen = false
            for (line in lines) {
                when {
                    line.startsWith("#EXTINF:") ->
                        pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                        sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                    line.startsWith("#EXT-X-ENDLIST") -> ended = true
                    line.startsWith("#EXT-X-BYTERANGE") -> byteRanges = true
                    line.startsWith("#EXT-X-MAP") -> {
                        val a = attributes(line)
                        if (a.containsKey("BYTERANGE")) byteRanges = true
                        if (init == null) init = a["URI"]?.let { resolveUrl(base, it) }
                    }
                    line.startsWith("#EXT-X-KEY") -> {
                        val a = attributes(line)
                        val method = a["METHOD"] ?: "NONE"
                        val uri = a["URI"]?.let { resolveUrl(base, it) }
                        if (keySeen && (uri != keyUrl || method != methodName(encryption))) keyChanges = true
                        if (!keySeen) {
                            keySeen = true
                            keyUrl = uri
                            iv = a["IV"]
                            encryption = when (method) {
                                "NONE" -> Encryption.NONE
                                "AES-128" -> Encryption.AES_128
                                else -> Encryption.UNSUPPORTED
                            }
                        }
                    }
                    !line.startsWith("#") -> {
                        resolveUrl(base, line)?.let { segments += HlsSegment(it, pendingDuration) }
                        pendingDuration = 0.0
                    }
                }
            }
            if (encryption == Encryption.AES_128 && keyUrl == null) encryption = Encryption.UNSUPPORTED
            return Media(segments, init, encryption, keyUrl, iv, sequence, ended, byteRanges, keyChanges)
        }

        private fun methodName(e: Encryption) = when (e) {
            Encryption.NONE -> "NONE"
            Encryption.AES_128 -> "AES-128"
            Encryption.UNSUPPORTED -> "SAMPLE-AES"
        }
    }
}
