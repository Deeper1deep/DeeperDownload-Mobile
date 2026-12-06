package com.deeper.download.core

/** A picture-only stream together with the sound stream that is joined to it. */
data class MergedChoice(val video: YouTubeDownloadOption, val audio: YouTubeDownloadOption)

private fun YouTubeDownloadOption.isAvc(): Boolean =
    codec == null || codec.lowercase().let { it.startsWith("avc") || it.contains("h264") || it.contains("h.264") }

private fun YouTubeDownloadOption.isMp4Video(): Boolean =
    isVideoOnly && extension.equals("mp4", ignoreCase = true) && (mimeType == null || mimeType.startsWith("video/mp4"))

private fun YouTubeDownloadOption.isWebmVideo(): Boolean =
    isVideoOnly && extension.equals("webm", ignoreCase = true) && (mimeType == null || mimeType.startsWith("video/webm"))

private fun YouTubeDownloadOption.isM4aAudio(): Boolean =
    isAudioOnly && extension.equals("m4a", ignoreCase = true) && (mimeType == null || mimeType.startsWith("audio/mp4"))

private fun YouTubeDownloadOption.isWebmAudio(): Boolean =
    isAudioOnly && extension.equals("webm", ignoreCase = true) && (mimeType == null || mimeType.startsWith("audio/webm"))

/** Which picture is preferred at one height: H.264 (plays everywhere), then VP9, then AV1. */
private fun YouTubeDownloadOption.codecRank(): Int = when {
    isMp4Video() && isAvc() -> 3
    isWebmVideo() -> 2
    else -> 1
}

/**
 * Pairs YouTube's picture-only streams with sound, for heights taller than the best stream that
 * already has sound. MP4 pictures (H.264 or AV1) go with the best M4A sound; WebM pictures (VP9)
 * with the best WebM sound. H.264 with M4A is joined by Android's own muxer, everything else by
 * ffmpeg; both copy the streams without re-encoding. One pairing per height (H.264 first, then
 * VP9, then AV1; then more frames per second, then higher bitrate), tallest first.
 */
fun pairVideoWithAudio(options: List<YouTubeDownloadOption>): List<MergedChoice> {
    val m4a = options.filter { it.isM4aAudio() }.maxByOrNull { it.bitrate }
    val webm = options.filter { it.isWebmAudio() }.maxByOrNull { it.bitrate }
    val bestCombined = options.filter { !it.isVideoOnly && !it.isAudioOnly }.maxOfOrNull { it.height } ?: 0
    fun soundFor(v: YouTubeDownloadOption) = if (v.isWebmVideo()) webm else m4a
    return options
        .filter { (it.isMp4Video() || it.isWebmVideo()) && it.height > bestCombined && soundFor(it) != null }
        .groupBy { it.height }
        .values
        .map { group ->
            group.maxWith(
                compareBy<YouTubeDownloadOption> { it.codecRank() }.thenBy { it.fps }.thenBy { it.bitrate },
            )
        }
        .sortedByDescending { it.height }
        .map { MergedChoice(it, soundFor(it)!!) }
}
