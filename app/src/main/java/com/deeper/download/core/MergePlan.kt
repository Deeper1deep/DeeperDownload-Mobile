package com.deeper.download.core

import android.os.Build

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
 * name and container, and whether Android's MediaMuxer can do it on the
 * device this plan was made for (see [planMerge]'s `sdkInt`) or a real
 * muxer (yt-dlp/ffmpeg) is required. No FFmpeg step exists in this app:
 * a plan with [needsExternalMuxer] true is a combination the quality
 * list must hide, never a combination it offers.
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

private fun baseName(name: String): String = name.substringBeforeLast('.', name)

private fun trackExtension(name: String): String = name.substringAfterLast('.', "").lowercase()

/**
 * The normalised video codec name (`h264`, `vp9`, `av1`, `h265`, …) for
 * an explicit codec string, or the extension-inferred codec when the
 * codec is null/blank. Null when neither source says anything usable.
 * The same rule serves [TrackFile]s (via [planMerge]) and extractor
 * streams (via [YouTubeQualityList]): a codec the extractor exposed
 * always wins over the extension guess.
 */
fun videoCodecName(codec: String?, extension: String): String? {
    codec?.takeIf { it.isNotBlank() }?.let { return normalizeVideoCodec(it) }
    return when (extension.lowercase()) {
        "mp4", "m4v", "mov" -> "h264"
        "webm" -> "vp9"
        else -> null // mkv and friends: could be anything
    }
}

/** The normalised audio codec name (`aac`, `opus`, `vorbis`, `mp3`) for an explicit codec string, or the extension-inferred codec. Null when unknown. */
fun audioCodecName(codec: String?, extension: String): String? {
    codec?.takeIf { it.isNotBlank() }?.let { return normalizeAudioCodec(it) }
    return when (extension.lowercase()) {
        "m4a", "aac" -> "aac"
        "mp3" -> "mp3"
        "opus" -> "opus"
        "ogg" -> "vorbis"
        "webm", "weba" -> "opus"
        else -> null
    }
}

private fun videoCodecOf(track: TrackFile): String? =
    videoCodecName(track.videoCodec, trackExtension(track.name))

private fun audioCodecOf(track: TrackFile): String? =
    audioCodecName(track.audioCodec, trackExtension(track.name))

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
 * The container MediaMuxer would write for this codec pair, or null when
 * no supported container exists. Only the MediaMuxer-only matrix:
 * H.264+AAC → `mp4`, VP9+Opus → `webm`, AV1+AAC → `mp4`. Every other
 * pair — including AV1+Opus, H.264+Opus, H.265, and unknown codecs —
 * has no supported container and must be hidden, never offered with a
 * guessed one.
 */
fun mergeContainerFor(videoCodec: String?, audioCodec: String?): String? {
    val v = videoCodec?.takeIf { it.isNotBlank() }?.let(::normalizeVideoCodec)
    val a = audioCodec?.takeIf { it.isNotBlank() }?.let(::normalizeAudioCodec)
    return when {
        v == "h264" && a == "aac" -> "mp4"
        v == "vp9" && a == "opus" -> "webm"
        v == "av1" && a == "aac" -> "mp4"
        else -> null
    }
}

/**
 * True when MediaMuxer can merge this codec pair into its container on a
 * device running [sdkInt]: H.264+AAC → MP4 on any SDK, VP9+Opus → WebM
 * only on SDK 29+, AV1+AAC → MP4 only on SDK 34+. Everything else is
 * unsupported at every SDK. [sdkInt] is injectable so the matrix is
 * testable without a phone; production callers pass the device SDK
 * (the default).
 */
fun mergeSupported(videoCodec: String?, audioCodec: String?, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
    val v = videoCodec?.takeIf { it.isNotBlank() }?.let(::normalizeVideoCodec)
    val a = audioCodec?.takeIf { it.isNotBlank() }?.let(::normalizeAudioCodec)
    return when {
        v == "h264" && a == "aac" -> true
        v == "vp9" && a == "opus" -> sdkInt >= 29
        v == "av1" && a == "aac" -> sdkInt >= 34
        else -> false
    }
}

/**
 * True when this plan's combination can be merged by MediaMuxer on a
 * device running [sdkInt]. A plan made by [planMerge] already carries
 * the device-SDK answer in [MergePlan.muxerCanMerge]; this check
 * re-derives the WebM SDK gate for callers that only kept the plan.
 */
fun MergePlan.isSupportedOn(sdkInt: Int): Boolean = when (container) {
    "mp4" -> muxerCanMerge
    "webm" -> muxerCanMerge && sdkInt >= 29
    else -> false
}

/**
 * Plans the merge of [video] and [audio] (two files of one download, as
 * yt-dlp's `bestvideo+bestaudio` produces).
 *
 * Container rules: webm-family video (vp8/vp9/av1) with a webm-family
 * audio (opus/vorbis) stays webm; h264 + aac/mp3 goes in mp4; everything
 * else — mixed families, unknown codecs, h265 — goes in mkv, the
 * container that holds anything. The `mkv` container is only ever a
 * planning label: no code in this app writes mkv, and the quality list
 * hides every row whose plan is not MediaMuxer-supported.
 *
 * [muxerCanMerge] now means "MediaMuxer can merge this pair on a device
 * running [sdkInt]" (default: this device): H.264+AAC → MP4 at any SDK,
 * VP9+Opus → WebM at SDK 29+, AV1+AAC → MP4 at SDK 34+, nothing else.
 * In particular VP9+Opus no longer reports "needs an external muxer"
 * unconditionally — on SDK 29+ MediaMuxer does it, below 29 the row is
 * hidden instead.
 */
fun planMerge(video: TrackFile, audio: TrackFile, sdkInt: Int = Build.VERSION.SDK_INT): MergePlan {
    val v = videoCodecOf(video)
    val a = audioCodecOf(audio)
    val webmVideo = v in setOf("vp8", "vp9", "av1")
    val webmAudio = a in setOf("opus", "vorbis")
    // A MediaMuxer-supported pair takes its container from the support
    // matrix (AV1+AAC → mp4, even though AV1 is webm-family by
    // extension). Everything else falls back to the old family rules,
    // which only ever label the plan — the quality list hides rows
    // whose plan MediaMuxer cannot merge.
    val container = mergeContainerFor(v, a) ?: when {
        webmVideo && webmAudio -> "webm"
        v == "h264" && a in setOf("aac", "mp3") -> "mp4"
        else -> "mkv"
    }
    val muxer = mergeSupported(v, a, sdkInt) && mergeContainerFor(v, a) == container
    return MergePlan(
        outputName = baseName(video.name) + "." + container,
        container = container,
        muxerCanMerge = muxer,
        needsExternalMuxer = !muxer,
        durationMismatchMs = kotlin.math.abs(video.durationMs - audio.durationMs),
    )
}
