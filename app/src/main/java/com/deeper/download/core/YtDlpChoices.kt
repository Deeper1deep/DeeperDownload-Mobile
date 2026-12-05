package com.deeper.download.core

/**
 * One thing the user can download from a video page that yt-dlp read. Pure data, so the rules
 * that build and order the list are tested without a phone.
 *
 * [audioUrl] is set when picture and sound are separate files: the app downloads both and joins
 * them. [isStream] marks an HLS playlist (downloaded piece by piece by the HLS downloader).
 */
data class YtChoice(
    val url: String,
    val audioUrl: String?,
    val extension: String,
    /** 0 for sound-only choices. */
    val height: Int,
    val fps: Int,
    /** Bytes (both files together when joined); -1 when unknown. */
    val sizeBytes: Long,
    val isAudioOnly: Boolean,
    val isStream: Boolean,
    /** Headers the file's server wants (from yt-dlp); also used for [audioUrl]. */
    val headers: Map<String, String> = emptyMap(),
) {
    /** `1080p`, `1080p · 60 fps`, or `audio` for sound-only. */
    val label: String
        get() = when {
            isAudioOnly -> "audio"
            height > 0 && fps > 30 -> "${height}p · $fps fps"
            height > 0 -> "${height}p"
            else -> ""
        }
}

private fun YtFormat.isHttp(): Boolean = protocol == "https" || protocol == "http"

private fun YtFormat.isHls(): Boolean = protocol?.startsWith("m3u8") == true

private fun YtFormat.isAvc(): Boolean = vcodec?.lowercase()?.let { it.startsWith("avc") || it.contains("h264") } == true

/** H.264 first (plays everywhere), then VP9, then anything else (AV1). */
private fun YtFormat.codecRank(): Int = when {
    isAvc() && ext == "mp4" -> 3
    ext == "webm" -> 2
    else -> 1
}

private fun YtFormat.isAac(): Boolean = acodec?.lowercase()?.startsWith("mp4a") == true

private fun YtFormat.bitrate(): Double = tbr ?: 0.0

private fun YtFormat.sizeOrMinus(): Long = fileSize ?: -1L

/**
 * Turns the formats yt-dlp listed into the choices to offer, best first, never more than [max]:
 *
 * 1. Files that already hold picture and sound (one per height).
 * 2. Taller pictures that come without sound, paired with sound they can be joined with: MP4
 *    pictures with AAC (M4A), WebM pictures with WebM sound. One per height, H.264 first.
 * 3. A combined HLS stream (one per height) when no file of that height exists.
 * 4. The best sound-only file, last.
 */
fun buildYtChoices(formats: List<YtFormat>, max: Int = 8): List<YtChoice> {
    val usable = formats.filter { !it.url.isNullOrBlank() }

    val combinedFiles = usable
        .filter { it.hasVideo && it.hasAudio && it.isHttp() }
        .groupBy { it.height ?: 0 }
        .values
        .map { group -> group.maxBy { it.bitrate() } }
        .map { it.toChoice(audio = null, stream = false) }
    val bestFileHeight = combinedFiles.maxOfOrNull { it.height } ?: 0

    val audioFiles = usable.filter { it.hasAudio && !it.hasVideo && it.isHttp() }
    val joinM4a = audioFiles.filter { it.ext == "m4a" && it.isAac() }.maxByOrNull { it.bitrate() }
    val joinWebm = audioFiles.filter { it.ext == "webm" }.maxByOrNull { it.bitrate() }
    fun soundFor(v: YtFormat): YtFormat? = if (v.ext == "webm") joinWebm else if (v.ext == "mp4") joinM4a else null
    val joined = usable
        .filter { it.hasVideo && !it.hasAudio && it.isHttp() && soundFor(it) != null && (it.height ?: 0) > bestFileHeight }
        .groupBy { it.height ?: 0 }
        .values
        .map { group ->
            group.maxWith(compareBy<YtFormat> { it.codecRank() }.thenBy { it.fps ?: 0.0 }.thenBy { it.bitrate() })
        }
        .map { it.toChoice(audio = soundFor(it), stream = false) }

    val knownHeights = (combinedFiles + joined).map { it.height }.toSet()
    val streams = usable
        .filter { it.hasVideo && it.hasAudio && it.isHls() && (it.height ?: 0) !in knownHeights }
        .groupBy { it.height ?: 0 }
        .values
        .map { group -> group.maxBy { it.bitrate() } }
        .map { it.toChoice(audio = null, stream = true) }

    val video = (joined + combinedFiles + streams).sortedWith(compareByDescending<YtChoice> { it.height }.thenByDescending { it.fps })
    val sound = audioFiles.maxByOrNull { it.bitrate() }?.let {
        YtChoice(it.url!!, null, it.ext.ifBlank { "m4a" }, 0, 0, it.sizeOrMinus(), isAudioOnly = true, isStream = false, headers = it.headers)
    }
    return (video + listOfNotNull(sound)).take(max)
}

private fun YtFormat.toChoice(audio: YtFormat?, stream: Boolean): YtChoice {
    val own = sizeOrMinus()
    val size = if (audio == null) own else if (own > 0 && audio.sizeOrMinus() > 0) own + audio.sizeOrMinus() else -1L
    return YtChoice(
        url = url!!,
        audioUrl = audio?.url,
        extension = if (stream) "ts" else ext.ifBlank { "mp4" },
        height = height ?: 0,
        fps = fps?.toInt() ?: 0,
        sizeBytes = size,
        isAudioOnly = false,
        isStream = stream,
        headers = headers,
    )
}
