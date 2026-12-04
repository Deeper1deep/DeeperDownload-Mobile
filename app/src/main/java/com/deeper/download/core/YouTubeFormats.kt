package com.deeper.download.core

/**
 * One video as the extractor found it, in the app's own shape: no extractor
 * types leak past the engine boundary, so this mapping is tested with
 * hand-built values and no network.
 */
data class ExtractedYouTubeVideo(
    val title: String?,
    /** Seconds; -1 when the extractor did not say. */
    val durationSeconds: Long,
    /** A live broadcast. Live streams are not downloadable in this version. */
    val isLive: Boolean,
    /** Combined (picture + sound) and picture-only streams. */
    val videoStreams: List<YouTubeStreamOption>,
    /** Sound-only streams. */
    val audioStreams: List<YouTubeStreamOption>,
    /** An HLS playlist address, when the extractor offered one. */
    val hlsUrl: String?,
)

/** One stream the extractor offered. [extension] has no dot (`mp4`, `m4a`, `opus`). */
data class YouTubeStreamOption(
    val url: String,
    val mimeType: String?,
    val extension: String,
    /** Picture height in pixels; 0 for sound-only streams and when unknown. */
    val height: Int,
    /** Bits per second; 0 when the extractor did not say. */
    val bitrate: Int,
    /** True when the stream carries picture but no sound (it needs a merge the app cannot do yet). */
    val isVideoOnly: Boolean,
)

/** One downloadable choice offered to the user, in the order it should be listed. */
data class YouTubeDownloadOption(
    val url: String,
    val mimeType: String?,
    val extension: String,
    val height: Int,
    val bitrate: Int,
    /** Picture without sound: shown disabled in the browser sheet, never offered in the add-link sheet. */
    val isVideoOnly: Boolean,
    val isAudioOnly: Boolean,
    /** -1 when unknown. */
    val estimatedBytes: Long,
    /** `720p`, `128 kbps`, or empty when nothing is known. */
    val label: String,
)

/**
 * Turns an extracted video into the choices the user picks from. Pure, so
 * the ordering and labelling rules are tested without a phone.
 *
 * Combined streams come first (tallest, then fastest), then sound-only
 * streams (fastest first), then picture-only streams (tallest first).
 * Picture-only streams stay in the list with [YouTubeDownloadOption.isVideoOnly]
 * set, so the browser sheet can show them as unavailable instead of hiding
 * the best quality silently; callers that cannot show a disabled choice
 * (the add-link sheet) drop them.
 */
object YouTubeFormats {

    fun options(video: ExtractedYouTubeVideo): List<YouTubeDownloadOption> {
        val combined = video.videoStreams.filterNot { it.isVideoOnly }
            .distinctBy { it.url }
            .sortedWith(compareByDescending<YouTubeStreamOption> { it.height }.thenByDescending { it.bitrate })
            .map { toOption(it, isAudioOnly = false, video.durationSeconds) }
        val audio = video.audioStreams
            .distinctBy { it.url }
            .sortedByDescending { it.bitrate }
            .map { toOption(it, isAudioOnly = true, video.durationSeconds) }
        val videoOnly = video.videoStreams.filter { it.isVideoOnly }
            .distinctBy { it.url }
            .sortedWith(compareByDescending<YouTubeStreamOption> { it.height }.thenByDescending { it.bitrate })
            .map { toOption(it, isAudioOnly = false, video.durationSeconds) }
        return combined + audio + videoOnly
    }

    private fun toOption(stream: YouTubeStreamOption, isAudioOnly: Boolean, durationSeconds: Long): YouTubeDownloadOption {
        val label = qualityLabel(stream.height, stream.bitrate.toLong())
        return YouTubeDownloadOption(
            url = stream.url,
            mimeType = stream.mimeType,
            extension = stream.extension,
            height = stream.height,
            bitrate = stream.bitrate,
            isVideoOnly = stream.isVideoOnly,
            isAudioOnly = isAudioOnly,
            estimatedBytes = estimatedBytes(stream.bitrate, durationSeconds),
            label = label,
        )
    }

    /** Size from bitrate × length; -1 when either is unknown. */
    fun estimatedBytes(bitrate: Int, durationSeconds: Long): Long {
        if (bitrate <= 0 || durationSeconds <= 0) return -1
        return bitrate.toLong() * durationSeconds / 8
    }

    /** `720` from `720p`, `720p60` or `720`; 0 when the resolution does not start with a number. */
    fun heightOf(resolution: String): Int {
        val digits = resolution.trim().takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }
}
