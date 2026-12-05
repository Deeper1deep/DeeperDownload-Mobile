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
    /** An ongoing live broadcast. Live streams are not downloadable in this version. */
    val isLive: Boolean,
    /** Combined (picture + sound) and picture-only streams. */
    val videoStreams: List<YouTubeStreamOption>,
    /** Sound-only streams. */
    val audioStreams: List<YouTubeStreamOption>,
    /** An HLS playlist address, when the extractor offered one. */
    val hlsUrl: String?,
    /** A stream that has just ended but is not yet encoded into a normal video (NewPipe `POST_LIVE_*`). */
    val isPostLive: Boolean = false,
    /** Raw counts as returned by the extractor, before any filtering, for diagnostics. */
    val rawVideoStreams: Int = 0,
    val rawAudioStreams: Int = 0,
    /** Streams the extractor delivered as DASH (the app has no DASH downloader). */
    val dashVideoStreams: Int = 0,
    val dashAudioStreams: Int = 0,
    /** Streams delivered by any other non-progressive method. */
    val nonProgressiveVideoStreams: Int = 0,
    val nonProgressiveAudioStreams: Int = 0,
)

/** One stream the extractor offered. [extension] has no dot (`mp4`, `m4a`, `opus`). */
data class YouTubeStreamOption(
    val url: String,
    val mimeType: String?,
    val extension: String,
    /** Picture height in pixels; 0 for sound-only streams and when unknown. */
    val height: Int,
    /** Bits per second; 0 when the extractor did not say. See [normalizeBitrateBps]: values below 1000 are the extractor's kilobits-per-second table values, already scaled to bits per second by the extractor mapping. */
    val bitrate: Int,
    /** True when the stream carries picture but no sound (it needs a merge the app cannot do yet). */
    val isVideoOnly: Boolean,
    /** Frames per second; 0 when unknown. Genuine only — never invented. */
    val fps: Int = 0,
    /** Video codec as the extractor names it (`avc1.640028`, `vp9`, `av01...`); null when unknown or for sound. */
    val codec: String? = null,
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
    /** Frames per second; 0 when unknown. */
    val fps: Int = 0,
    /** Video codec as the extractor names it; null when unknown or for sound. */
    val codec: String? = null,
)

/** Why one extractor stream was rejected before it could reach the sheet. Counted, never logged with its URL. */
enum class YouTubeRejectionReason {
    BLANK_URL,
    NON_HTTP_URL,
    IMAGE_OR_STORYBOARD,
    SEGMENT_AS_FILE,
    UNSUPPORTED_MANIFEST,
    MIME_MISMATCH,
    BAD_EXTENSION,
    IMPLAUSIBLE_METADATA,
    DUPLICATE,
}

/** What validation kept from one extraction, with the rejections counted by category for diagnostics. */
data class YouTubePresentation(
    val options: List<YouTubeDownloadOption>,
    val rejectedByCategory: Map<YouTubeRejectionReason, Int>,
    /** Validated combined + picture-only streams. */
    val validatedVideo: Int,
    /** Validated sound-only streams. */
    val validatedAudio: Int,
    /** True when at least one combined (picture + sound) stream survived. */
    val hasCombinedVideo: Boolean,
    /** An HLS playlist address worth offering, or null. */
    val hlsUrl: String?,
) {
    /** True when at least one downloadable choice survived validation. */
    val hasDownloadable: Boolean get() = options.isNotEmpty()

    /** True when every surviving choice is sound-only: never a video download. */
    val isAudioOnly: Boolean get() = options.isNotEmpty() && options.all { it.isAudioOnly }

    /** Total rejected candidates. */
    val rejectedCount: Int get() = rejectedByCategory.values.sum()
}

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
 *
 * Every candidate is validated first ([validateYouTubeOption]): storyboards,
 * thumbnails, stream segments, manifests and image entries are rejected on
 * type and metadata, never on size alone — a legitimate short or small file
 * is never rejected for being small. A candidate whose bitrate is unreliable
 * keeps its stream with the bitrate omitted, rather than being rejected.
 */
object YouTubeFormats {

    fun options(video: ExtractedYouTubeVideo): List<YouTubeDownloadOption> = presentation(video).options

    fun presentation(video: ExtractedYouTubeVideo): YouTubePresentation {
        val rejected = LinkedHashMap<YouTubeRejectionReason, Int>()
        fun reject(reason: YouTubeRejectionReason) {
            rejected[reason] = (rejected[reason] ?: 0) + 1
        }

        val validatedVideo = ArrayList<YouTubeStreamOption>()
        for (raw in video.videoStreams) {
            val reason = validateYouTubeOption(raw, isAudio = false)
            if (reason != null) {
                reject(reason)
            } else {
                validatedVideo += raw.copy(bitrate = reliableBitrateBps(raw.bitrate), fps = fpsOf(raw.fps))
            }
        }
        val validatedAudio = ArrayList<YouTubeStreamOption>()
        for (raw in video.audioStreams) {
            val reason = validateYouTubeOption(raw, isAudio = true)
            if (reason != null) {
                reject(reason)
            } else {
                validatedAudio += raw.copy(bitrate = reliableBitrateBps(raw.bitrate), fps = 0)
            }
        }

        val combined = validatedVideo.filterNot { it.isVideoOnly }
            .distinctBy { it.url }
            .sortedWith(compareByDescending<YouTubeStreamOption> { it.height }.thenByDescending { it.bitrate })
            .map { toOption(it, isAudioOnly = false, video.durationSeconds) }
        val audio = validatedAudio
            .distinctBy { it.url }
            .sortedByDescending { it.bitrate }
            .map { toOption(it, isAudioOnly = true, video.durationSeconds) }
        val videoOnly = validatedVideo.filter { it.isVideoOnly }
            .distinctBy { it.url }
            .sortedWith(compareByDescending<YouTubeStreamOption> { it.height }.thenByDescending { it.bitrate })
            .map { toOption(it, isAudioOnly = false, video.durationSeconds) }
        val merged = (combined + audio + videoOnly).distinctBy { it.url }
        // No duplicate choices for the same stream: same picture, speed,
        // container, frame rate and kind is the same choice even under
        // another signed URL. Different frame rates stay distinct.
        val deduped = ArrayList<YouTubeDownloadOption>()
        val seenKeys = HashSet<String>()
        for (option in merged) {
            val key = "${option.height}|${option.bitrate}|${option.extension.lowercase()}|${option.fps}|${option.isVideoOnly}|${option.isAudioOnly}"
            if (seenKeys.add(key)) deduped += option else reject(YouTubeRejectionReason.DUPLICATE)
        }
        val hasCombined = deduped.any { !it.isVideoOnly && !it.isAudioOnly }
        val hls = validatedHlsUrl(video.hlsUrl, ::reject)
        return YouTubePresentation(
            options = deduped,
            rejectedByCategory = rejected,
            validatedVideo = validatedVideo.size,
            validatedAudio = validatedAudio.size,
            hasCombinedVideo = hasCombined,
            hlsUrl = hls,
        )
    }

    /** True when the HLS presentation should be offered: no combined stream survived, and the extractor offered a usable playlist address. */
    fun needsHlsPresentation(presentation: YouTubePresentation): Boolean =
        !presentation.hasCombinedVideo && !presentation.hlsUrl.isNullOrBlank()

    /** The default video choice: the first combined stream, or null when only sound-only / picture-only choices exist. Never an audio-only stream. */
    fun defaultVideoOption(options: List<YouTubeDownloadOption>): YouTubeDownloadOption? =
        options.firstOrNull { !it.isVideoOnly && !it.isAudioOnly }

    private fun validatedHlsUrl(hlsUrl: String?, reject: (YouTubeRejectionReason) -> Unit): String? {
        if (hlsUrl.isNullOrBlank()) return null
        val url = hlsUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            reject(YouTubeRejectionReason.NON_HTTP_URL)
            return null
        }
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        val looksLikePlaylist = path.contains(".m3u8") || path.contains("hls_playlist") ||
            path.contains("hls_variant") || path.contains("/hls/")
        if (!looksLikePlaylist) {
            reject(YouTubeRejectionReason.UNSUPPORTED_MANIFEST)
            return null
        }
        return url
    }

    /**
     * Type/metadata validation for one extractor candidate. Returns the
     * rejection reason, or null when the candidate may be offered. Never
     * rejects for size, duration, a missing bitrate, or a missing height:
     * those only make the size/label unknown.
     */
    fun validateYouTubeOption(option: YouTubeStreamOption, isAudio: Boolean): YouTubeRejectionReason? {
        val url = option.url.trim()
        if (url.isEmpty()) return YouTubeRejectionReason.BLANK_URL
        if (!url.startsWith("http://") && !url.startsWith("https://")) return YouTubeRejectionReason.NON_HTTP_URL
        val lower = url.lowercase()
        val path = lower.substringBefore('#').substringBefore('?')
        val lastSegment = path.substringAfterLast('/')
        val extension = lastSegment.substringAfterLast('.', "")
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        val mime = option.mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("image/") || host == "i.ytimg.com" || host.endsWith(".ytimg.com") ||
            lastSegment.contains("storyboard") || extension in IMAGE_EXTENSIONS
        ) {
            return YouTubeRejectionReason.IMAGE_OR_STORYBOARD
        }
        if (extension in SEGMENT_EXTENSIONS || SEGMENT_NAME.containsMatchIn(lastSegment)) {
            return YouTubeRejectionReason.SEGMENT_AS_FILE
        }
        if (extension == "m3u8" || extension == "mpd" || path.contains(".m3u8") || path.contains(".mpd")) {
            return YouTubeRejectionReason.UNSUPPORTED_MANIFEST
        }
        if (isAudio && mime.startsWith("video/")) return YouTubeRejectionReason.MIME_MISMATCH
        if (!isAudio && mime.startsWith("audio/")) return YouTubeRejectionReason.MIME_MISMATCH
        val allowed = if (isAudio) AUDIO_EXTENSIONS else VIDEO_EXTENSIONS
        if (option.extension.lowercase() !in allowed) return YouTubeRejectionReason.BAD_EXTENSION
        if (option.height < 0 || option.height > 4320) return YouTubeRejectionReason.IMPLAUSIBLE_METADATA
        return null
    }

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
    private val SEGMENT_EXTENSIONS = setOf("ts", "m4s", "cmfv", "cmfa")
    private val SEGMENT_NAME = Regex("""(^|[-_./])(seg|segment|chunk|frag|fragment)[-_]?\d+""", RegexOption.IGNORE_CASE)
    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp", "avi", "flv")
    private val AUDIO_EXTENSIONS = setOf("m4a", "opus", "weba", "mp3", "ogg", "aac", "flac", "wav", "oga")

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
            fps = if (isAudioOnly) 0 else stream.fps,
            codec = if (isAudioOnly) null else stream.codec,
        )
    }

    /** Size from bitrate × length; -1 when either is unknown or the bitrate is not a credible stream bitrate. */
    fun estimatedBytes(bitrate: Int, durationSeconds: Long): Long {
        if (bitrate < 1000 || durationSeconds <= 0) return -1
        return bitrate.toLong() * durationSeconds / 8
    }

    /** `720` from `720p`, `720p60` or `720`; 0 when the resolution does not start with a number. */
    fun heightOf(resolution: String): Int {
        val digits = resolution.trim().takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }
}

/**
 * Normalises one raw extractor bitrate to bits per second.
 *
 * NewPipe's `ItagItem` table stores the *average* bitrate of the standard
 * audio itags in kilobits per second (itag 249 → 50, 250 → 70, 251 → 160,
 * 139 → 48, 140 → 128), while the player response's `bitrate` field is in
 * bits per second (e.g. 80052). A raw value below 1000 cannot be bits per
 * second for a usable stream — 160 bps cannot carry audio — so it is the
 * table's kilobits value and is scaled once. Values already in bits per
 * second pass through unchanged, so this never double-scales. Unknown
 * (0 or negative, including the extractor's `UNKNOWN_BITRATE`) stays 0.
 */
fun normalizeBitrateBps(raw: Int): Int = when {
    raw <= 0 -> 0
    raw < 1000 -> raw * 1000
    else -> raw
}

/**
 * A bitrate worth showing or estimating from: normalised, and at least
 * 8 kbps. Anything smaller after normalisation is not a credible stream
 * bitrate and is treated as unknown (0), never displayed as `1 kbps`.
 */
fun reliableBitrateBps(raw: Int): Int {
    val normalised = normalizeBitrateBps(raw)
    return if (normalised == 0 || normalised >= 8000) normalised else 0
}

/** The audio bitrate in bits per second: the precise `bitrate` field first, the (kilobits-scale) `averageBitrate` table value second, normalised. */
fun audioBitrateBps(preciseBitrate: Int, averageBitrate: Int): Int =
    reliableBitrateBps(preciseBitrate).takeIf { it > 0 } ?: reliableBitrateBps(averageBitrate)

/** The video bitrate in bits per second, normalised from the extractor's raw value. */
fun videoBitrateBps(raw: Int): Int = reliableBitrateBps(raw)

/** A frame rate worth showing: 1–240 fps, else unknown (0). The extractor's "not applicable" sentinel is negative. */
fun fpsOf(rawFps: Int): Int = if (rawFps in 1..240) rawFps else 0

/**
 * The WebView page title of a YouTube video, without the ` - YouTube`
 * suffix the browser appends, so a filename built from the page title
 * carries the video title itself. Null when the title has nothing usable.
 */
private val TITLE_SUFFIX = Regex("^(.*?)\\s*[-\u2013\u2014|]\\s*YouTube$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

fun cleanYouTubePageTitle(title: String?): String? {
    val text = title?.trim().orEmpty()
    if (text.isEmpty()) return null
    val match = TITLE_SUFFIX.matchEntire(text)
    val cleaned = if (match != null) match.groupValues[1].trim() else text
    return cleaned.takeIf { it.isNotBlank() }
}
