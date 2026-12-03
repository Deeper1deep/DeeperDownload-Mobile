package com.deeper.download.core

/** Which stage of a yt-dlp run a progress line belongs to. */
enum class YtStage { DOWNLOADING, MERGING, POSTPROCESSING, DONE, UNKNOWN }

/**
 * One parsed yt-dlp output line. Fields yt-dlp did not print (or printed
 * as "Unknown") are null. [downloadedBytes] is derived from the percent
 * and the total when both are known.
 */
data class YtProgress(
    val percent: Double? = null,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val speedBps: Long? = null,
    val etaSeconds: Int? = null,
    val stage: YtStage = YtStage.UNKNOWN,
    val fragmentIndex: Int? = null,
    val fragmentCount: Int? = null,
)

private val PERCENT_LINE = Regex(
    """\[download]\s+(\d+(?:\.\d+)?)%\s+of\s+~?\s*(\S+)(?:\s+at\s+(.+?))?(?:\s+ETA\s+(\S+))?(?:\s+in\s+\S+)?\s*""",
)
private val FRAGMENT_LINE = Regex("""\[download] Downloading fragment (\d+) of (\d+)""")
private val DESTINATION_LINE = Regex("""\[download] Destination: .+""")
private val ALREADY_LINE = Regex("""\[download] .+ has already been downloaded""")

/** Parses a yt-dlp size token ("120.5MiB", "512KiB", "1.2GiB", "900B") into bytes, or null. */
fun parseYtSize(token: String): Long? {
    val match = Regex("""(\d+(?:\.\d+)?)\s*(B|KiB|MiB|GiB|TiB)?""").matchEntire(token.trim()) ?: return null
    val value = match.groupValues[1].toDoubleOrNull() ?: return null
    val factor = when (match.groupValues[2]) {
        "KiB" -> 1024L
        "MiB" -> 1024L * 1024
        "GiB" -> 1024L * 1024 * 1024
        "TiB" -> 1024L * 1024 * 1024 * 1024
        else -> 1L // B or unit-less
    }
    return (value * factor).toLong()
}

/** Parses a yt-dlp speed token ("2.3MiB/s") into bytes per second; "Unknown" / "Unknown B/s" give null. */
fun parseYtSpeed(token: String): Long? {
    if (token.startsWith("Unknown", ignoreCase = true)) return null
    return parseYtSize(token.removeSuffix("/s"))
}

/** Parses a yt-dlp ETA token ("00:31", "01:02:03") into seconds; "Unknown" gives null. */
fun parseYtEta(token: String): Int? {
    if (token.equals("Unknown", ignoreCase = true)) return null
    val parts = token.split(":").map { it.toIntOrNull() ?: return null }
    return when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> null
    }
}

/**
 * Parses one line of yt-dlp output (run with `--newline`) into
 * [YtProgress], or returns null for lines that carry no progress
 * (extractor chatter, warnings, …).
 */
fun parseYtDlpProgress(line: String): YtProgress? {
    val text = line.trim()
    PERCENT_LINE.matchEntire(text)?.let { m ->
        val percent = m.groupValues[1].toDoubleOrNull()
        val total = parseYtSize(m.groupValues[2])
        val downloaded = if (percent != null && total != null) (total * percent / 100.0).toLong() else null
        return YtProgress(
            percent = percent,
            downloadedBytes = downloaded,
            totalBytes = total,
            speedBps = m.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { parseYtSpeed(it) },
            etaSeconds = m.groupValues.getOrNull(4)?.takeIf { it.isNotEmpty() }?.let { parseYtEta(it) },
            stage = YtStage.DOWNLOADING,
        )
    }
    FRAGMENT_LINE.matchEntire(text)?.let { m ->
        return YtProgress(
            stage = YtStage.DOWNLOADING,
            fragmentIndex = m.groupValues[1].toIntOrNull(),
            fragmentCount = m.groupValues[2].toIntOrNull(),
        )
    }
    if (DESTINATION_LINE.matches(text) || ALREADY_LINE.matches(text)) {
        return YtProgress(stage = YtStage.DOWNLOADING)
    }
    if (text.startsWith("[Merger]")) return YtProgress(stage = YtStage.MERGING)
    if (text.startsWith("[VideoConvertor]") || text.startsWith("[ExtractAudio]") ||
        text.startsWith("[EmbedSubtitle]") || text.startsWith("[Metadata]") || text.startsWith("[Fixup")
    ) {
        return YtProgress(stage = YtStage.POSTPROCESSING)
    }
    return null
}
