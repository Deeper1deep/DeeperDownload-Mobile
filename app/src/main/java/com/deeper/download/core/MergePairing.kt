package com.deeper.download.core

/** A picture-only stream together with the sound stream that is joined to it. */
data class MergedChoice(val video: YouTubeDownloadOption, val audio: YouTubeDownloadOption)

/** H.264 is the one picture codec Android's MP4 muxer takes on every version; AV1 and VP9 pictures are left alone. */
private fun YouTubeDownloadOption.isAvc(): Boolean =
    codec == null || codec.lowercase().let { it.startsWith("avc") || it.contains("h264") || it.contains("h.264") }

private fun YouTubeDownloadOption.isMp4Video(): Boolean =
    isVideoOnly && extension.equals("mp4", ignoreCase = true) && (mimeType == null || mimeType.startsWith("video/mp4")) && isAvc()

private fun YouTubeDownloadOption.isM4aAudio(): Boolean =
    isAudioOnly && extension.equals("m4a", ignoreCase = true) && (mimeType == null || mimeType.startsWith("audio/mp4"))

/**
 * Pairs YouTube's picture-only MP4 streams with the best M4A sound stream, for heights taller
 * than the best stream that already has sound. Android can join MP4 picture and M4A sound without
 * any extra library; picture-only streams in other formats stay unavailable. One pairing per
 * height (the one with more frames per second, then the higher bitrate), tallest first.
 */
fun pairVideoWithAudio(options: List<YouTubeDownloadOption>): List<MergedChoice> {
    val audio = options.filter { it.isM4aAudio() }.maxByOrNull { it.bitrate } ?: return emptyList()
    val bestCombined = options.filter { !it.isVideoOnly && !it.isAudioOnly }.maxOfOrNull { it.height } ?: 0
    return options
        .filter { it.isMp4Video() && it.height > bestCombined }
        .groupBy { it.height }
        .values
        .map { group -> group.maxWith(compareBy<YouTubeDownloadOption> { it.fps }.thenBy { it.bitrate }) }
        .sortedByDescending { it.height }
        .map { MergedChoice(it, audio) }
}
