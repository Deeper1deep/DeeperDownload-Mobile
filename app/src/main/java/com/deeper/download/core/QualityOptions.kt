package com.deeper.download.core

/**
 * One downloadable quality of the page's main video, as the media sheet's
 * picker lists it. Pure data, so the label and ordering rules are testable
 * without a phone.
 */
data class QualityOption(
    val url: String,
    val height: Int,
    /** Bits per second; 0 when the stream does not say. */
    val bandwidth: Long,
    /** Estimated total size in bytes; -1 when unknown. */
    val estimatedBytes: Long,
    /** True when picture and sound are separate streams (downloading needs a merge the app cannot do yet). */
    val separateAudio: Boolean = false,
)

/**
 * `1080p` from the height; the bitrate when the height is unknown; empty
 * when neither is known. A bitrate below 1000 bps is not a credible stream
 * bitrate (see [normalizeBitrateBps]) and is omitted rather than rounded
 * up to a fabricated `1 kbps`.
 */
fun qualityLabel(height: Int, bandwidth: Long): String = when {
    height > 0 -> "${height}p"
    bandwidth >= 1000 -> "${bandwidth / 1000} kbps"
    else -> ""
}

/**
 * The display label for one quality row: genuine resolution and frame rate
 * for video (`1080p · 60 fps`), genuine bitrate and format for audio
 * (`160 kbps · M4A`). Nothing is invented: a missing height, frame rate,
 * bitrate or format is simply left out, and a bitrate below 1000 bps is
 * omitted rather than shown as `1 kbps`.
 */
fun streamQualityLabel(
    height: Int,
    fps: Int,
    bandwidth: Long,
    mimeType: String?,
    extension: String?,
    isAudioOnly: Boolean,
): String {
    val format = formatDisplayName(mimeType, extension)
    return if (isAudioOnly) {
        val parts = ArrayList<String>()
        if (bandwidth >= 1000) parts += "${bandwidth / 1000} kbps"
        if (format != null) parts += format
        parts.joinToString(" · ")
    } else if (height > 0) {
        val parts = ArrayList<String>()
        parts += "${height}p"
        if (fps > 0) parts += "$fps fps"
        parts.joinToString(" · ")
    } else if (bandwidth >= 1000) {
        "${bandwidth / 1000} kbps"
    } else {
        ""
    }
}

/** The container/format name for a label (`M4A`, `OPUS`, `WEBM`, `MP4`), or null when nothing genuine is known. */
fun formatDisplayName(mimeType: String?, extension: String?): String? {
    val ext = extension?.trim()?.trimStart('.')?.lowercase()?.takeIf { it.isNotEmpty() }
    if (ext != null) {
        return when (ext) {
            "m4a" -> "M4A"
            "opus" -> "OPUS"
            "weba" -> "WEBM"
            "webm" -> "WEBM"
            "mp4" -> "MP4"
            "mkv" -> "MKV"
            "mov" -> "MOV"
            "mp3" -> "MP3"
            "ogg" -> "OGG"
            "aac" -> "AAC"
            "flac" -> "FLAC"
            "wav" -> "WAV"
            else -> ext.uppercase()
        }
    }
    return when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "audio/mp4" -> "M4A"
        "audio/webm" -> "WEBM"
        "audio/opus" -> "OPUS"
        "audio/mpeg" -> "MP3"
        "audio/ogg" -> "OGG"
        "audio/aac" -> "AAC"
        "audio/flac" -> "FLAC"
        "audio/wav", "audio/x-wav" -> "WAV"
        "video/mp4" -> "MP4"
        "video/webm" -> "WEBM"
        "video/x-matroska" -> "MKV"
        "video/quicktime" -> "MOV"
        else -> null
    }
}

/** The size shown next to a quality (`350 MB` in the app's formatting), or null when the size is unknown. */
fun qualitySizeText(estimatedBytes: Long): String? =
    if (estimatedBytes > 0) Format.bytes(estimatedBytes) else null

/** Best first — taller wins, then faster — with the same address never listed twice. */
fun sortQualities(options: List<QualityOption>): List<QualityOption> =
    options.distinctBy { it.url }
        .sortedWith(compareByDescending<QualityOption> { it.height }.thenByDescending { it.bandwidth })
