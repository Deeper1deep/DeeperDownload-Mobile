package com.deeper.download.core

/**
 * One downloaded track file. [videoCodec]/[audioCodec] are yt-dlp codec
 * names ("avc1…", "vp09…", "mp4a…", "opus", …) when known; when null, the
 * codec is guessed from the file extension (mp4 → h264, m4a → aac,
 * webm → vp9/opus, …), and an .mkv guess stays unknown on purpose.
 */
data class TrackFile(
    val name: String,
    val durationMs: Long,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
)

/**
 * How a separate video and audio track should be merged: the output file
 * name and container, and whether Android's MediaMuxer can do it (it
 * writes MP4 only, and for our purposes only h264 + aac is safe) or a
 * real muxer (yt-dlp/ffmpeg) is required.
 */
data class MergePlan(
    val outputName: String,
    /** "mp4", "mkv" or "webm". */
    val container: String,
    val muxerCanMerge: Boolean,
    val needsExternalMuxer: Boolean,
    /** Absolute difference between the two tracks' durations; large values warn of a bad pairing. */
    val durationMismatchMs: Long,
)

private fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

private fun baseName(name: String): String = name.substringBeforeLast('.', name)

private fun videoCodecOf(track: TrackFile): String? {
    track.videoCodec?.takeIf { it.isNotBlank() }?.let { return normalizeVideoCodec(it) }
    return when (extensionOf(track.name)) {
        "mp4", "m4v", "mov" -> "h264"
        "webm" -> "vp9"
        else -> null // mkv and friends: could be anything
    }
}

private fun audioCodecOf(track: TrackFile): String? {
    track.audioCodec?.takeIf { it.isNotBlank() }?.let { return normalizeAudioCodec(it) }
    return when (extensionOf(track.name)) {
        "m4a", "aac" -> "aac"
        "mp3" -> "mp3"
        "opus" -> "opus"
        "ogg" -> "vorbis"
        "webm" -> "opus"
        else -> null
    }
}

private fun normalizeVideoCodec(codec: String): String {
    val c = codec.lowercase()
    return when {
        c.startsWith("avc") || c.contains("h264") -> "h264"
        c.startsWith("hev") || c.startsWith("hvc") || c.contains("h265") -> "h265"
        c.startsWith("vp09") || c.startsWith("vp9") -> "vp9"
        c.startsWith("vp08") || c.startsWith("vp8") -> "vp8"
        c.startsWith("av01") || c.contains("av1") -> "av1"
        else -> c
    }
}

private fun normalizeAudioCodec(codec: String): String {
    val c = codec.lowercase()
    return when {
        c.startsWith("mp4a") || c.contains("aac") -> "aac"
        c.contains("opus") -> "opus"
        c.contains("vorbis") -> "vorbis"
        c.contains("mp3") -> "mp3"
        else -> c
    }
}

/**
 * Plans the merge of [video] and [audio] (two files of one download, as
 * yt-dlp's `bestvideo+bestaudio` produces).
 *
 * Container rules: webm-family video (vp8/vp9/av1) with a webm-family
 * audio (opus/vorbis) stays webm; h264 + aac/mp3 goes in mp4; everything
 * else — mixed families, unknown codecs, h265 — goes in mkv, the
 * container that holds anything. MediaMuxer can merge only the
 * h264 + aac → mp4 case.
 */
fun planMerge(video: TrackFile, audio: TrackFile): MergePlan {
    val v = videoCodecOf(video)
    val a = audioCodecOf(audio)
    val webmVideo = v in setOf("vp8", "vp9", "av1")
    val webmAudio = a in setOf("opus", "vorbis")
    val container = when {
        webmVideo && webmAudio -> "webm"
        v == "h264" && a in setOf("aac", "mp3") -> "mp4"
        else -> "mkv"
    }
    val muxer = container == "mp4" && v == "h264" && a == "aac"
    return MergePlan(
        outputName = baseName(video.name) + "." + container,
        container = container,
        muxerCanMerge = muxer,
        needsExternalMuxer = !muxer,
        durationMismatchMs = kotlin.math.abs(video.durationMs - audio.durationMs),
    )
}
