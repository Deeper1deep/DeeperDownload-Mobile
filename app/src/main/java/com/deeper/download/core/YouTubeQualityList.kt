package com.deeper.download.core

import android.os.Build

/**
 * The user-facing YouTube quality list: one row per downloadable video
 * quality, built deterministically from an extraction.
 *
 * This replaces the raw validated list ([YouTubeFormats.presentation])
 * as the source of choices in the browser sheet and the Add-Link flow.
 * [YouTubeFormats.presentation] is kept for validation, diagnostics and
 * the HLS-fallback rule; this list is what the user picks from.
 *
 * Rules (DL parity, adapted to MediaMuxer-only merging):
 *
 * - Candidates are the validated combined streams plus every validated
 *   picture-only stream (from [ExtractedYouTubeVideo.videoStreams] and
 *   from the extractor's separate [ExtractedYouTubeVideo.videoOnlyStreams]
 *   list), paired with audio. DASH-delivery streams are candidates when
 *   they carry a URL; video-only HLS streams are skipped outright (they
 *   cannot be paired, in DL and here). Validation is
 *   [YouTubeFormats.validateYouTubeOption], reused, never re-implemented.
 * - Sorting, best first: height desc, FPS desc, combined/direct before
 *   paired, codec rank H.264=0 / VP9=1 / AV1=2 / unknown last, bitrate
 *   desc, then deterministic tie-breakers (container, URL). The sort is
 *   total, so the list does not depend on the extractor's input order.
 * - Deduplication key: height + normalised FPS (FPS > 30 preserved,
 *   FPS ≤ 30 → 0) + normalised container (mp4/m4v → MP4, webm family →
 *   WEBM). Bitrate is never in the key: near-duplicate streams collapse
 *   to one row, the first after sorting. An AV1 row is a separate key
 *   (with the ` AV1` suffix) and only for MP4-family output; a combined
 *   row and a paired row for the same quality/container share a key and
 *   only the combined (direct) row is kept.
 * - Audio pairing: audios are ranked original-language first,
 *   auto-dubbed (dubbed) last, bitrate desc — see [pairAudio] for the
 *   documented fallback when the extractor reported no track type.
 *   A picture-only stream becomes a row only when a compatible audio
 *   exists whose pair MediaMuxer can merge on this device ([mergeSupported]);
 *   rows with no compatible audio are hidden, never shown incomplete.
 * - Exactly one audio-only option: the best ranked audio. Unsupported
 *   codec/container combinations are hidden entirely, never disabled.
 * - Sizes: a stream's authoritative `contentLength` when the extractor
 *   exposed one, else bitrate × duration, else unknown (-1). A paired
 *   row's size is video + audio, or unknown (-1) when either side is
 *   unknown. A combined row never double-adds audio.
 */
object YouTubeQualityList {

    /** Builds the quality list for one extraction. [sdkInt] is injectable so SDK-gated rows are testable without a phone. */
    fun buildQualityList(
        video: ExtractedYouTubeVideo,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): List<YouTubeDownloadOption> {
        val duration = video.durationSeconds
        val audios = validatedAudios(video, duration)
        val rankedAudios = audios.sortedWith(audioComparator)
        val bestM4a = rankedAudios.firstOrNull { it.isM4aFamily }
        val bestWebm = rankedAudios.firstOrNull { it.isWebmFamily }

        val validatedVideo = validatedVideos(video, duration)
        val rows = ArrayList<YouTubeDownloadOption>()

        for (candidate in validatedVideo) {
            if (candidate.stream.isVideoOnly) {
                pairVideo(candidate, bestM4a, bestWebm, sdkInt)?.let { rows += it }
            } else {
                rows += combinedRow(candidate)
            }
        }

        val sortedRows = rows.sortedWith(videoRowComparator)
        val deduped = ArrayList<YouTubeDownloadOption>()
        val seenKeys = HashSet<String>()
        for (row in sortedRows) {
            val key = dedupKey(row)
            if (seenKeys.add(key)) deduped += row
        }

        rankedAudios.firstOrNull()?.let { audio ->
            deduped += YouTubeDownloadOption(
                url = audio.stream.url,
                mimeType = audio.stream.mimeType,
                extension = audio.stream.extension,
                height = 0,
                bitrate = audio.stream.bitrate,
                isVideoOnly = false,
                isAudioOnly = true,
                estimatedBytes = audio.size,
                label = streamQualityLabel(0, 0, audio.stream.bitrate.toLong(), audio.stream.mimeType, audio.stream.extension, true),
                fps = 0,
                sourceKey = audioStableKey(audio.stream.extension),
            )
        }
        return deduped
    }

    // ------------------------------------------------------------------ keys

    /**
     * The stable, URL-independent key for one video quality:
     * `{height}p[{fps}]|{MP4|WEBM}[ AV1]`, with `+A` appended for a
     * combined stream. FPS is normalised the same way as the dedup key
     * (FPS > 30 preserved, FPS ≤ 30 omitted). The key contains no URL,
     * no bitrate and no format id, so a fresh extraction re-derives the
     * same key for the same quality.
     */
    fun stableKeyFor(height: Int, fps: Int, container: String, isAv1: Boolean, isCombined: Boolean): String {
        val fpsPart = if (fps > 30) "[$fps]" else ""
        return "${height}p$fpsPart|$container" +
            (if (isAv1) " AV1" else "") +
            (if (isCombined) "+A" else "")
    }

    /** The stable key for the one audio-only option: `audio|{EXT}`. */
    fun audioStableKey(extension: String): String = "audio|" + audioKeyExtension(extension)

    /**
     * The AV1 alternative of a key, for [YouTubeKeyResolver]: the same
     * key with ` AV1` added or removed (inserted before a trailing
     * `+A`). Audio keys have no AV1 alternative and are returned
     * unchanged.
     */
    fun alternateStableKey(key: String): String {
        if (key.startsWith("audio|")) return key
        if (key.contains(" AV1")) return key.replaceFirst(" AV1", "")
        return if (key.endsWith("+A")) key.dropLast(2) + " AV1+A" else key + " AV1"
    }

    /** The display label for one video row: `1080p · 60 fps · MP4`, `1440p · 2K · MP4`, `2160p · 4K · MP4`, `4320p · 8K · MP4`. No raw codec or bitrate clutter; the AV1 suffix appears only on the AV1 row. */
    internal fun qualityListLabel(height: Int, fps: Int, bitrate: Int, container: String, isAv1: Boolean): String {
        val parts = ArrayList<String>()
        if (height > 0) {
            parts += "${height}p"
            when {
                height >= 4320 -> parts += "8K"
                height >= 2160 -> parts += "4K"
                height >= 1440 -> parts += "2K"
            }
            if (fps > 0) parts += "$fps fps"
        } else if (bitrate >= 1000) {
            parts += "${bitrate / 1000} kbps"
        }
        parts += container + if (isAv1) " AV1" else ""
        return parts.joinToString(" · ")
    }

    // ------------------------------------------------------------------ validation

    private data class ValidVideo(
        val stream: YouTubeStreamOption,
        val videoCodec: String?,
        val isAv1: Boolean,
        val size: Long,
    )

    private data class ValidAudio(
        val stream: YouTubeStreamOption,
        val audioCodec: String?,
        val size: Long,
    ) {
        /** Original-language rank: 0 = original, 1 = unknown, 2 = dubbed. See [pairAudio]. */
        val languageRank: Int get() = when {
            stream.isOriginal -> 0
            stream.isDubbed -> 2
            else -> 1
        }
        val isM4aFamily: Boolean get() =
            stream.extension.lowercase() in setOf("m4a", "mp4", "aac") && audioCodec == "aac"
        val isWebmFamily: Boolean get() =
            stream.extension.lowercase() in setOf("webm", "weba", "opus") && audioCodec == "opus"
    }

    private val audioComparator = compareBy<ValidAudio> { it.languageRank }
        .thenByDescending { it.stream.bitrate }
        .thenBy { it.stream.extension.lowercase() }
        .thenBy { it.stream.url }

    private val videoRowComparator = compareByDescending<YouTubeDownloadOption> { it.height }
        .thenByDescending { it.fps }
        .thenByDescending { it.isCombined }
        .thenBy { codecRankOf(it) }
        .thenByDescending { it.bitrate }
        .thenBy { it.extension.lowercase() }
        .thenBy { it.url }

    // The codec rank is not stored on the option; it is recovered from
    // the row kind for sorting only. Paired AV1 rows sort after paired
    // non-AV1 rows at the same height/container because their key
    // carries the AV1 suffix — the rank here only breaks exact ties
    // between rows the dedup key already separates, so recovering it
    // from the label suffix is sufficient and deterministic.
    private fun codecRankOf(option: YouTubeDownloadOption): Int = when {
        option.label.contains(" AV1") -> 2
        option.mergeContainer == "webm" -> 1
        option.isCombined && option.extension.lowercase() == "webm" -> 1
        else -> 0
    }

    private fun validatedVideos(video: ExtractedYouTubeVideo, durationSeconds: Long): List<ValidVideo> {
        val seen = HashSet<String>()
        val out = ArrayList<ValidVideo>()
        val all = video.videoStreams + video.videoOnlyStreams
        for (raw in all) {
            if (!seen.add(raw.url)) continue
            // HLS video-only streams are skipped outright (DL parity):
            // an HLS playlist address cannot be paired with audio, and
            // the HLS fallback is offered separately through hlsUrl.
            if (raw.isHls && raw.isVideoOnly) continue
            if (YouTubeFormats.validateYouTubeOption(raw, isAudio = false) != null) continue
            val stream = raw.copy(bitrate = reliableBitrateBps(raw.bitrate), fps = fpsOf(raw.fps))
            val codec = videoCodecName(stream.codec, stream.extension)
            out += ValidVideo(stream, codec, codec == "av1", streamSize(stream, durationSeconds))
        }
        return out
    }

    private fun validatedAudios(video: ExtractedYouTubeVideo, durationSeconds: Long): List<ValidAudio> {
        val seen = HashSet<String>()
        val out = ArrayList<ValidAudio>()
        for (raw in video.audioStreams) {
            if (!seen.add(raw.url)) continue
            if (YouTubeFormats.validateYouTubeOption(raw, isAudio = true) != null) continue
            val stream = raw.copy(bitrate = reliableBitrateBps(raw.bitrate), fps = 0)
            out += ValidAudio(stream, audioCodecName(stream.codec, stream.extension), streamSize(stream, durationSeconds))
        }
        return out
    }

    /** A stream's size: the extractor's authoritative content length when known, else the bitrate × duration estimate, else -1 (unknown). Never 0 as an invented estimate. */
    private fun streamSize(stream: YouTubeStreamOption, durationSeconds: Long): Long {
        if (stream.contentLength > 0) return stream.contentLength
        return YouTubeFormats.estimatedBytes(stream.bitrate, durationSeconds)
    }

    // ------------------------------------------------------------------ pairing

    /**
     * Pairs one picture-only stream with audio, or returns null when no
     * compatible, mergeable audio exists (the row is then hidden).
     *
     * Audio preference, in order:
     * 1. The best audio of the video's own container family (MP4 video →
     *    M4A/AAC first; WebM video → WebM/Opus first), ranked
     *    original-language first, dubbed last, bitrate desc.
     * 2. The best audio of the other family, but only when [mergeSupported]
     *    says MediaMuxer can merge the resulting pair on this device.
     *    Cross-family pairs that the matrix does not support (H.264+Opus,
     *    VP9+AAC, AV1+Opus) never produce a row.
     *
     * Language fallback (documented): when the extractor reported no
     * track type for an audio stream, neither [YouTubeStreamOption.isOriginal]
     * nor [YouTubeStreamOption.isDubbed] is set. Such a stream ranks
     * *between* original and dubbed (rank 1): it loses to a positively
     * identified original track and wins over a positively identified
     * dubbed track, with bitrate breaking ties inside each rank. No
     * language status is ever fabricated from the track id, the file
     * name, or the absence of metadata. Descriptive and secondary
     * tracks likewise rank in the middle: they are neither the original
     * nor a dub.
     */
    private fun pairVideo(
        candidate: ValidVideo,
        bestM4a: ValidAudio?,
        bestWebm: ValidAudio?,
        sdkInt: Int,
    ): YouTubeDownloadOption? {
        val preferWebm = candidate.videoCodec == "vp9" || candidate.videoCodec == "vp8"
        val ordered = if (preferWebm) listOfNotNull(bestWebm, bestM4a) else listOfNotNull(bestM4a, bestWebm)
        for (audio in ordered) {
            val container = mergeContainerFor(candidate.videoCodec, audio.audioCodec) ?: continue
            if (!mergeSupported(candidate.videoCodec, audio.audioCodec, sdkInt)) continue
            val size = if (candidate.size > 0 && audio.size > 0) candidate.size + audio.size else -1
            val extension = container
            return YouTubeDownloadOption(
                url = candidate.stream.url,
                mimeType = if (container == "webm") "video/webm" else "video/mp4",
                extension = extension,
                height = candidate.stream.height,
                bitrate = candidate.stream.bitrate,
                isVideoOnly = false,
                isAudioOnly = false,
                estimatedBytes = size,
                label = qualityListLabel(candidate.stream.height, candidate.stream.fps, candidate.stream.bitrate, container.uppercase(), candidate.isAv1),
                fps = candidate.stream.fps,
                audioUrl = audio.stream.url,
                mergeContainer = container,
                sourceKey = stableKeyFor(candidate.stream.height, candidate.stream.fps, container.uppercase(), candidate.isAv1, isCombined = false),
                isCombined = false,
                videoCodec = reportedCodec(candidate),
            )
        }
        return null
    }

    private fun combinedRow(candidate: ValidVideo): YouTubeDownloadOption {
        val container = normaliseContainer(candidate.stream.extension)
        return YouTubeDownloadOption(
            url = candidate.stream.url,
            mimeType = candidate.stream.mimeType,
            extension = candidate.stream.extension,
            height = candidate.stream.height,
            bitrate = candidate.stream.bitrate,
            isVideoOnly = false,
            isAudioOnly = false,
            estimatedBytes = candidate.size,
            label = qualityListLabel(candidate.stream.height, candidate.stream.fps, candidate.stream.bitrate, container, candidate.isAv1),
            fps = candidate.stream.fps,
            sourceKey = stableKeyFor(candidate.stream.height, candidate.stream.fps, container, candidate.isAv1, isCombined = true),
            isCombined = true,
            videoCodec = reportedCodec(candidate),
        )
    }

    /** The codec only when the extractor really named one: [ValidVideo.videoCodec] may be inferred from the extension. */
    private fun reportedCodec(candidate: ValidVideo): String? =
        candidate.stream.codec?.takeIf { it.isNotBlank() }?.let { candidate.videoCodec }

    private fun dedupKey(option: YouTubeDownloadOption): String {
        val container = if (option.mergeContainer != null) option.mergeContainer.uppercase() else normaliseContainer(option.extension)
        val isAv1 = option.label.contains(" AV1")
        val fps = if (option.fps > 30) option.fps else 0
        return "${option.height}|$fps|$container" + if (isAv1) " AV1" else ""
    }

    /** `mp4`/`m4v` → `MP4`, webm family → `WEBM`, anything else → the uppercased extension. */
    internal fun normaliseContainer(extension: String): String = when (extension.lowercase().trimStart('.')) {
        "mp4", "m4v" -> "MP4"
        "webm", "weba" -> "WEBM"
        else -> extension.lowercase().trimStart('.').uppercase()
    }

    private fun audioKeyExtension(extension: String): String = when (extension.lowercase().trimStart('.')) {
        "m4a", "mp4", "aac" -> "M4A"
        "webm", "weba" -> "WEBM"
        "opus" -> "OPUS"
        "mp3" -> "MP3"
        "ogg" -> "OGG"
        "flac" -> "FLAC"
        "wav" -> "WAV"
        else -> extension.lowercase().trimStart('.').uppercase()
    }
}
