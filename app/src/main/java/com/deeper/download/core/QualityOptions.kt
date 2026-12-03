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

/** `1080p` from the height; the bitrate when the height is unknown; empty when neither is known. */
fun qualityLabel(height: Int, bandwidth: Long): String = when {
    height > 0 -> "${height}p"
    bandwidth > 0 -> "${(bandwidth / 1000).coerceAtLeast(1)} kbps"
    else -> ""
}

/** The size shown next to a quality (`350 MB` in the app's formatting), or null when the size is unknown. */
fun qualitySizeText(estimatedBytes: Long): String? =
    if (estimatedBytes > 0) Format.bytes(estimatedBytes) else null

/** Best first — taller wins, then faster — with the same address never listed twice. */
fun sortQualities(options: List<QualityOption>): List<QualityOption> =
    options.distinctBy { it.url }
        .sortedWith(compareByDescending<QualityOption> { it.height }.thenByDescending { it.bandwidth })
