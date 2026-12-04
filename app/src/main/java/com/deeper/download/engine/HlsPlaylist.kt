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

    /** `1080p`, `720p`... or the bitrate when the stream does not say its size. A bitrate below 1000 bps is omitted, never rounded up to a fabricated `1 kbps`. */
    val label: String
        get() = when {
            height > 0 -> "${height}p"
            bandwidth >= 1000 -> "${bandwidth / 1000} kbps"
            else -> ""
        }

    fun estimatedBytes(durationSeconds: Double): Long =
        if (bandwidth >= 1000 && durationSeconds > 0) (bandwidth / 8.0 * durationSeconds).toLong() else -1
}

data class HlsSegment(val url: String, val durationSeconds: Double)

sealed interface HlsPlaylist {
    /** A list of quality levels. */
    data class Master(
        val variants: List<HlsVariant>,
        /** Playlists of the separate audio tracks (EXT-X-MEDIA TYPE=AUDIO with a URI). */
        val audioUrls: List<String> = emptyList(),
        /** Playlists of the subtitle tracks (EXT-X-MEDIA TYPE=SUBTITLES with a URI). Parsed, not downloaded: the app has no subtitle sidecar support yet (D08). */
        val subtitleUrls: List<String> = emptyList(),
    ) : HlsPlaylist {
        /** True when every variant needs a separate audio track: no variant can be downloaded as a complete file (D08). */
        val needsSeparateAudio: Boolean get() = variants.isNotEmpty() && variants.all { it.separateAudio }
    }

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
        /** The IV in force for each segment, in segment order: a KEY line's IV, or null to derive it from the segment number (D07). */
        val segmentIvs: List<String?> = emptyList(),
        /** A later `#EXT-X-MAP` with a different init section (or one arriving after segments started) is not modelled (D07). */
        val initChanges: Boolean = false,
    ) : HlsPlaylist {
        val durationSeconds: Double get() = segments.sumOf { it.durationSeconds }
        val supported: Boolean
            get() = ended && !usesByteRanges && !keyChanges && !initChanges && encryption != Encryption.UNSUPPORTED && segments.isNotEmpty()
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
                    val uri = lines.getOrNull(j)?.let { resolveUrl(base, it, inheritQuery = true) }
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
                if (a["TYPE"] == "AUDIO") a["URI"]?.takeIf { it.isNotEmpty() }?.let { resolveUrl(base, it, inheritQuery = true) } else null
            }.distinct()
            val subtitleUrls = lines.filter { it.startsWith("#EXT-X-MEDIA") }.mapNotNull { line ->
                val a = attributes(line)
                if (a["TYPE"] == "SUBTITLES") a["URI"]?.takeIf { it.isNotEmpty() }?.let { resolveUrl(base, it, inheritQuery = true) } else null
            }.distinct()
            return Master(distinct, audioUrls, subtitleUrls)
        }

        private fun media(lines: List<String>, base: String): Media {
            val segments = ArrayList<HlsSegment>()
            val segmentIvs = ArrayList<String?>()
            var pendingDuration = 0.0
            var init: String? = null
            var initChanges = false
            var keyUrl: String? = null
            var currentIv: String? = null
            var encryption = Encryption.NONE
            var keyChanges = false
            var ended = false
            var byteRanges = false
            var sequence = 0L
            var keySeen = false
            var keyMethod: String? = null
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
                        val mapUri = a["URI"]?.let { resolveUrl(base, it, inheritQuery = true) }
                        if (mapUri != null) {
                            // A different init section later in the playlist, or
                            // one arriving only after segments started, is a
                            // change the downloader does not model: reject the
                            // playlist rather than joining pieces with the
                            // wrong init section (D07).
                            if (init != null && mapUri != init) initChanges = true
                            if (init == null && segments.isNotEmpty()) initChanges = true
                            if (init == null) init = mapUri
                        }
                    }
                    line.startsWith("#EXT-X-KEY") -> {
                        val a = attributes(line)
                        val method = a["METHOD"] ?: "NONE"
                        val uri = a["URI"]?.let { resolveUrl(base, it, inheritQuery = true) }
                        val keyFormat = a["KEYFORMAT"]
                        if (keyFormat != null && keyFormat != "identity") {
                            // Only the identity key format (raw 16-byte key
                            // over HTTP) is supported; anything else (e.g. a
                            // DRM key system) must be refused, not fetched.
                            encryption = Encryption.UNSUPPORTED
                            keySeen = true
                        } else if (keySeen && (uri != keyUrl || method != keyMethod)) {
                            keyChanges = true
                        } else {
                            if (!keySeen) {
                                keySeen = true
                                keyUrl = uri
                                keyMethod = method
                                encryption = when (method) {
                                    "NONE" -> Encryption.NONE
                                    "AES-128" -> Encryption.AES_128
                                    else -> Encryption.UNSUPPORTED
                                }
                            }
                            // Same key, new IV: IV rotation. The new IV
                            // governs the segments that follow it; earlier
                            // segments keep theirs (D07). An absent IV
                            // means "derive from the sequence number", so
                            // it clears the in-force IV.
                            currentIv = a["IV"]
                        }
                    }
                    !line.startsWith("#") -> {
                        resolveUrl(base, line, inheritQuery = true)?.let {
                            segments += HlsSegment(it, pendingDuration)
                            segmentIvs += currentIv
                        }
                        pendingDuration = 0.0
                    }
                }
            }
            // The playlist-level IV is the first segment's IV (the one the
            // original single-IV code kept); per-segment values govern in
            // the downloader via segmentIvs.
            val firstIv = segmentIvs.firstOrNull()
            if (encryption == Encryption.AES_128 && keyUrl == null) encryption = Encryption.UNSUPPORTED
            return Media(segments, init, encryption, keyUrl, firstIv, sequence, ended, byteRanges, keyChanges, segmentIvs, initChanges)
        }
    }
}
