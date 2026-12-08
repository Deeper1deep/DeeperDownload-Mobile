package com.deeper.download.core

import kotlin.math.ceil

/** Why a DASH presentation cannot be downloaded as a complete file. */
enum class DashProblem {
    /** `type="dynamic"`: live streams need manifest refreshing, which is not supported. */
    LIVE,

    /** DRM. The app never tries to get around it. */
    PROTECTED,

    /** Several periods: joining only the first would silently produce a partial file. */
    MULTI_PERIOD,

    /** No video or audio representation at all. */
    EMPTY,
}

/** One quality the user can pick. [key] names the representations and is stored with the download. */
data class DashChoice(
    val key: String,
    /** 0 for sound only. */
    val height: Int,
    val bandwidth: Long,
    val label: String,
    val extension: String,
    val mimeType: String,
    /** -1 when the manifest gives no duration or bandwidth. */
    val estimatedBytes: Long,
    val audioOnly: Boolean,
)

/** One request: a whole address, or a byte range of it ("first-last"). */
data class DashPiece(val url: String, val range: String? = null)

/** What to fetch for one track. [singleFile] means the one piece is the complete file. */
data class DashTrack(val pieces: List<DashPiece>, val singleFile: Boolean)

class DashPlanException(reason: String) : Exception(reason)

const val DASH_KEY_PREFIX = "dash:"

/** No real presentation has more segments than this (11 hours of 2-second segments). */
private const val MAX_DASH_PIECES = 20_000

/**
 * The address stored for one quality. All qualities share the manifest, so a fragment (never sent to
 * the server) keeps their addresses, rows and typed names apart.
 */
fun dashVariantUrl(manifestUrl: String, key: String): String =
    manifestUrl.substringBefore('#') + "#dash=" + Integer.toHexString(key.hashCode())

fun isDashKey(key: String?): Boolean = key?.startsWith(DASH_KEY_PREFIX) == true

fun dashProblem(manifest: DashManifest): DashProblem? = when {
    manifest.isLive -> DashProblem.LIVE
    manifest.periodCount > 1 -> DashProblem.MULTI_PERIOD
    manifest.videos.isEmpty() && manifest.audios.isEmpty() -> DashProblem.EMPTY
    // A protected track cannot be left out quietly: the result would lack picture or sound.
    manifest.videos.isNotEmpty() && manifest.videos.all { it.isProtected } -> DashProblem.PROTECTED
    manifest.audios.isNotEmpty() && manifest.audios.all { it.isProtected } -> DashProblem.PROTECTED
    else -> null
}

private fun repKey(rep: DashRepresentation): String =
    (rep.id ?: "${rep.height ?: 0}x${rep.bandwidth}").replace('|', '_')

private fun isWebm(rep: DashRepresentation): Boolean = rep.mimeType?.endsWith("/webm", ignoreCase = true) == true

/** The sound that goes with [video]: the manifest's first language, the same container family, the best bitrate. */
private fun audioFor(manifest: DashManifest, video: DashRepresentation): DashRepresentation? {
    val usable = manifest.audios.filterNot { it.isProtected }
    val language = usable.firstOrNull()?.language
    val sameLanguage = usable.filter { it.language == language }
    return sameLanguage.filter { isWebm(it) == isWebm(video) }.maxByOrNull { it.bandwidth }
        ?: sameLanguage.maxByOrNull { it.bandwidth }
}

private fun estimate(bandwidth: Long, durationSeconds: Double?): Long =
    if (bandwidth <= 0 || durationSeconds == null || durationSeconds <= 0) -1 else (bandwidth / 8.0 * durationSeconds).toLong()

/** The choices, best first: one per picture height, or the best sound when there is no picture. */
fun dashChoices(manifest: DashManifest): List<DashChoice> {
    val videos = manifest.videos.filterNot { it.isProtected }
    if (videos.isEmpty()) {
        val audio = manifest.audios.filterNot { it.isProtected }.maxByOrNull { it.bandwidth } ?: return emptyList()
        val webm = isWebm(audio)
        return listOf(
            DashChoice(
                key = "$DASH_KEY_PREFIX|${repKey(audio)}",
                height = 0,
                bandwidth = audio.bandwidth,
                label = "${audio.bandwidth / 1000} kbps",
                extension = if (webm) "webm" else "m4a",
                mimeType = if (webm) "audio/webm" else "audio/mp4",
                estimatedBytes = estimate(audio.bandwidth, manifest.durationSeconds),
                audioOnly = true,
            ),
        )
    }
    return videos
        .groupBy { it.height ?: 0 }
        .map { (height, group) ->
            // At equal height MP4 wins: it plays in more places.
            val video = group.filterNot { isWebm(it) }.maxByOrNull { it.bandwidth } ?: group.maxBy { it.bandwidth }
            val audio = audioFor(manifest, video)
            val webm = isWebm(video) && (audio == null || isWebm(audio))
            val bandwidth = video.bandwidth + (audio?.bandwidth ?: 0)
            DashChoice(
                key = "$DASH_KEY_PREFIX${repKey(video)}|${audio?.let { repKey(it) }.orEmpty()}",
                height = height,
                bandwidth = video.bandwidth,
                label = if (height > 0) "${height}p" else "${video.bandwidth / 1000} kbps",
                extension = if (webm) "webm" else "mp4",
                mimeType = if (webm) "video/webm" else "video/mp4",
                estimatedBytes = estimate(bandwidth, manifest.durationSeconds),
                audioOnly = false,
            )
        }
        .sortedWith(compareByDescending<DashChoice> { it.height }.thenByDescending { it.bandwidth })
}

/** The representations a stored [key] names (picture, sound), or null when the manifest no longer has them. */
fun selectDashTracks(manifest: DashManifest, key: String): Pair<DashRepresentation?, DashRepresentation?>? {
    if (!isDashKey(key)) return null
    val parts = key.removePrefix(DASH_KEY_PREFIX).split('|')
    if (parts.size != 2) return null
    val (videoKey, audioKey) = parts
    fun find(list: List<DashRepresentation>, wanted: String): DashRepresentation? =
        list.firstOrNull { !it.isProtected && repKey(it) == wanted }
    val video = if (videoKey.isEmpty()) null else find(manifest.videos, videoKey) ?: return null
    val audio = if (audioKey.isEmpty()) null else find(manifest.audios, audioKey) ?: return null
    if (video == null && audio == null) return null
    return video to audio
}

/** Every request needed for one representation, in the order the bytes must be joined. */
fun dashTrack(rep: DashRepresentation, durationSeconds: Double?): DashTrack {
    val base = rep.baseUrl ?: throw DashPlanException("No address for a track")
    val track = when (val info = rep.segments) {
        DashSegmentInfo.None -> DashTrack(listOf(DashPiece(base)), singleFile = true)
        // One media file; its own byte ranges describe the initialization and index inside it.
        is DashSegmentInfo.SegmentBase -> {
            val init = info.initializationUrl
            if (init == null || init == base) {
                DashTrack(listOf(DashPiece(base)), singleFile = true)
            } else {
                DashTrack(listOf(DashPiece(init), DashPiece(base)), singleFile = false)
            }
        }
        is DashSegmentInfo.SegmentList -> {
            if (info.segments.isEmpty()) throw DashPlanException("Empty segment list")
            val init = if (info.initializationUrl != null || info.initializationRange != null) {
                listOf(DashPiece(info.initializationUrl ?: base, info.initializationRange))
            } else {
                emptyList()
            }
            DashTrack(init + info.segments.map { DashPiece(it.mediaUrl ?: base, it.mediaRange) }, singleFile = false)
        }
        is DashSegmentInfo.Template -> templateTrack(rep, info, base, durationSeconds)
    }
    if (track.pieces.size > MAX_DASH_PIECES) throw DashPlanException("Too many segments")
    track.pieces.forEach { piece ->
        val scheme = piece.url.substringBefore(':').lowercase()
        if (scheme != "http" && scheme != "https") throw DashPlanException("Unsupported address")
        if (piece.range != null && !BYTE_RANGE.matches(piece.range)) throw DashPlanException("Bad byte range")
    }
    return track
}

private val BYTE_RANGE = Regex("""\d+-\d+""")

private fun templateTrack(
    rep: DashRepresentation,
    info: DashSegmentInfo.Template,
    base: String,
    durationSeconds: Double?,
): DashTrack {
    val media = info.mediaTemplate ?: throw DashPlanException("No segment template")
    fun url(template: String, number: Long?, time: Long?): String {
        val expanded = expandDashTemplate(template, rep.id, number, time, rep.bandwidth)
        if ('$' in expanded && "$$" !in template) throw DashPlanException("Unsupported template")
        return runCatching { java.net.URI(base).resolve(expanded).toString() }
            .getOrElse { throw DashPlanException("Bad segment address") }
    }
    val pieces = ArrayList<DashPiece>()
    info.initializationTemplate?.let { pieces += DashPiece(url(it, null, null)) }
    var number = info.startNumber.toLong()
    val timescale = info.timescale.coerceAtLeast(1)

    fun add(time: Long) {
        if (pieces.size > MAX_DASH_PIECES) throw DashPlanException("Too many segments")
        pieces += DashPiece(url(media, number, time))
        number++
    }

    if (info.timeline.isNotEmpty()) {
        info.timeline.forEachIndexed { index, entry ->
            if (entry.duration <= 0) throw DashPlanException("Bad segment timeline")
            val count = if (entry.repeat >= 0) {
                entry.repeat + 1L
            } else {
                // "Until the next entry, or the end of the period."
                val end = info.timeline.getOrNull(index + 1)?.startTime
                    ?: info.presentationTimeOffset + ((durationSeconds ?: throw DashPlanException("Unknown duration")) * timescale).toLong()
                (end - entry.startTime + entry.duration - 1) / entry.duration
            }
            if (count > MAX_DASH_PIECES) throw DashPlanException("Too many segments")
            for (k in 0 until count) add(entry.startTime + k * entry.duration)
        }
    } else {
        val units = info.durationUnits?.takeIf { it > 0 } ?: throw DashPlanException("No segment duration")
        val seconds = durationSeconds?.takeIf { it > 0 } ?: throw DashPlanException("Unknown duration")
        // The small tolerance keeps a rounded duration from asking for a segment that does not exist.
        val count = ceil(seconds * timescale / units - 0.001).toLong().coerceAtLeast(1)
        if (count > MAX_DASH_PIECES) throw DashPlanException("Too many segments")
        for (k in 0 until count) add(k * units)
    }
    return DashTrack(pieces, singleFile = false)
}
