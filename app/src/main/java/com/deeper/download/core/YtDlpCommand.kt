package com.deeper.download.core

/**
 * Everything [buildYtDlpArgs] needs for one yt-dlp run. The title is
 * cleaned here (see the output template), so callers pass the raw page
 * title. [rateLimitKbps] is in kibibytes per second, yt-dlp's `-r` unit.
 */
data class YtDlpOptions(
    val url: String,
    val outputDir: String,
    val title: String,
    /** Cap for the merge selector, e.g. 1080; null takes the best available. */
    val maxHeight: Int? = null,
    /** An explicit format selector (e.g. one format id, or "137+140"); wins over [maxHeight]. */
    val formatId: String? = null,
    val audioOnly: Boolean = false,
    /** Extraction format for [audioOnly]: "mp3" or "m4a". */
    val audioFormat: String = "mp3",
    /** Subtitle languages to download (e.g. ["en", "ar"]); empty means none. */
    val subtitles: List<String> = emptyList(),
    val allSubtitles: Boolean = false,
    val referer: String? = null,
    val userAgent: String? = null,
    /** Path of a Netscape-format cookies file, when the page needs a login. */
    val cookiesFile: String? = null,
    /** Treat the URL as one video even when it points at a playlist. */
    val singleVideo: Boolean = false,
    val playlistStart: Int? = null,
    val playlistEnd: Int? = null,
    /** yt-dlp's item selector, e.g. "1-3,7" — used instead of start/end when given. */
    val playlistItems: String? = null,
    val rateLimitKbps: Long? = null,
)

/**
 * Builds the yt-dlp argument list for [options] — arguments only, no
 * binary name and no shell string, so nothing needs quoting or escaping:
 * every value (spaces, unicode, `&`, …) travels as exactly one list
 * element. The URL is always last.
 *
 * Always includes `--newline` (one progress event per line, which the
 * progress parser relies on) and an output template of
 * `<dir>/<cleaned title>.%(ext)s`.
 */
fun buildYtDlpArgs(options: YtDlpOptions): List<String> {
    val args = ArrayList<String>()
    args += "--newline"
    args += "--no-warnings"

    // Format selection.
    if (options.audioOnly) {
        args += listOf("-f", "bestaudio/best", "-x", "--audio-format", options.audioFormat)
    } else {
        val format = options.formatId ?: when (val h = options.maxHeight) {
            null -> "bestvideo+bestaudio/best"
            else -> "bestvideo[height<=$h]+bestaudio/best"
        }
        args += listOf("-f", format)
    }

    // Output template from the cleaned title.
    val dir = options.outputDir.trimEnd('/')
    val name = sanitizeFileName(options.title).ifBlank { "video" }
    args += listOf("-o", "$dir/$name.%(ext)s")

    // Subtitles (auto-generated ones included: many videos have only those).
    if (options.allSubtitles) {
        args += listOf("--write-subs", "--write-auto-subs", "--write-all-subs")
    } else if (options.subtitles.isNotEmpty()) {
        args += listOf("--write-subs", "--write-auto-subs", "--sub-langs", options.subtitles.joinToString(","))
    }

    // Headers and cookies.
    options.referer?.takeIf { it.isNotBlank() }?.let { args += listOf("--referer", it) }
    options.userAgent?.takeIf { it.isNotBlank() }?.let { args += listOf("--user-agent", it) }
    options.cookiesFile?.takeIf { it.isNotBlank() }?.let { args += listOf("--cookies", it) }

    // Playlist handling.
    if (options.singleVideo) {
        args += "--no-playlist"
    } else {
        options.playlistItems?.takeIf { it.isNotBlank() }?.let { args += listOf("--playlist-items", it) }
        options.playlistStart?.let { args += listOf("--playlist-start", it.toString()) }
        options.playlistEnd?.let { args += listOf("--playlist-end", it.toString()) }
    }

    options.rateLimitKbps?.takeIf { it > 0 }?.let { args += listOf("--limit-rate", "${it}K") }

    args += options.url
    return args
}
