package com.deeper.download.core

/**
 * How the media sheet arranges one YouTube video's choices. [YouTubeQualityList]
 * already decided what can be downloaded or merged on this device; this only
 * decides where each of those rows goes. Pure, so it is tested without a phone.
 */
data class SheetChoice(
    val height: Int,
    /** Frames per second, 0 when unknown. */
    val fps: Int,
    /** `mp4`, `webm`, `m4a`… without a dot; null when not known. */
    val container: String?,
    /** The extractor's codec, normalised (`h264`, `vp9`, `av1`); null when it did not say. */
    val videoCodec: String?,
    val isAudioOnly: Boolean,
    /** False for the HLS playlist fallback, which is saved as joined segments. */
    val isDirectFile: Boolean,
    /** False for a picture that needs sound the app cannot pair with it. */
    val isDownloadable: Boolean,
)

data class YouTubeSheetLayout<T>(
    /** One row per standard quality; the first one is the recommended one. */
    val recommended: List<T>,
    /** Other containers and codecs, and heights outside the standard ones. */
    val moreFormats: List<T>,
    val audio: List<T>,
    /** HLS playlists. */
    val advanced: List<T>,
) {
    val videoCount: Int get() = recommended.size
}

/** The heights offered up front. */
val RECOMMENDED_HEIGHTS = listOf(1080, 720, 480, 360, 240)

private fun codecPreference(choice: SheetChoice): Int = when (choice.videoCodec) {
    "h264" -> 0
    "vp9" -> 2
    "av1" -> 3
    // Unknown codec: an MP4 plays in more places than anything else.
    else -> if (choice.container.equals("mp4", ignoreCase = true)) 1 else 4
}

/**
 * Arranges [items]. For each standard height the highest frame rate wins,
 * then H.264/MP4 over the rest; every other video row is kept under "more
 * formats". A video with none of the standard heights shows its best row per
 * height instead, so the main list is never empty while video exists.
 * Rows that cannot be downloaded are dropped.
 */
fun <T> layoutYouTubeSheet(items: List<T>, choiceOf: (T) -> SheetChoice): YouTubeSheetLayout<T> {
    val usable = items.filter { choiceOf(it).isDownloadable }
    val advanced = usable.filter { !choiceOf(it).isDirectFile }
    val direct = usable.filter { choiceOf(it).isDirectFile }
    val audio = direct.filter { choiceOf(it).isAudioOnly }
    val video = direct.filter { !choiceOf(it).isAudioOnly }.sortedWith(
        compareByDescending<T> { choiceOf(it).height }
            .thenByDescending { choiceOf(it).fps }
            .thenBy { codecPreference(choiceOf(it)) },
    )
    val bestPerHeight = video.distinctBy { choiceOf(it).height }
    val recommended = bestPerHeight.filter { choiceOf(it).height in RECOMMENDED_HEIGHTS }
        .ifEmpty { bestPerHeight.take(RECOMMENDED_HEIGHTS.size) }
    val chosen = recommended.toSet()
    return YouTubeSheetLayout(recommended, video.filterNot { it in chosen }, audio, advanced)
}

/** `MP4 · H.264`, `WebM · VP9`; only the parts that are really known. Empty when neither is. */
fun sheetFormatLine(container: String?, videoCodec: String?): String {
    val containerName = when (val c = container?.trim()?.trimStart('.')?.lowercase()) {
        null, "" -> null
        "webm", "weba" -> "WebM"
        else -> c.uppercase()
    }
    val codecName = when (videoCodec) {
        "h264" -> "H.264"
        "h265" -> "H.265"
        "vp8" -> "VP8"
        "vp9" -> "VP9"
        "av1" -> "AV1"
        else -> null
    }
    return listOfNotNull(containerName, codecName).joinToString(" · ")
}
