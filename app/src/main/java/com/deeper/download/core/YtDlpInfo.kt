package com.deeper.download.core

/** One downloadable format from yt-dlp's `-J` output. Sizes are bytes; null when yt-dlp did not say. */
data class YtFormat(
    val formatId: String,
    val ext: String,
    val height: Int? = null,
    val width: Int? = null,
    val fps: Double? = null,
    val vcodec: String? = null,
    val acodec: String? = null,
    /** `filesize` when exact, else `filesize_approx`, else null. */
    val fileSize: Long? = null,
    val exactSize: Boolean = false,
    val tbr: Double? = null,
    val protocol: String? = null,
    val note: String? = null,
    /** The direct address of this format, when yt-dlp gave one. */
    val url: String? = null,
    /** Headers yt-dlp sends for this address (user agent, referer, cookies); empty when none. */
    val headers: Map<String, String> = emptyMap(),
) {
    val hasVideo: Boolean get() = vcodec != null && vcodec != "none"
    val hasAudio: Boolean get() = acodec != null && acodec != "none"
}

/** One subtitle language and the formats it is offered in (extensions, e.g. "vtt"). */
data class YtSubtitle(val language: String, val exts: List<String>)

/** One playlist entry: enough to list it and to download it later by URL. */
data class YtPlaylistEntry(val index: Int, val id: String?, val title: String?, val url: String?)

/**
 * The parsed form of one yt-dlp `-J` / `--dump-json` document: a single
 * video, or a playlist (then [entries] is filled and the video fields
 * describe the playlist itself).
 */
data class YtVideoInfo(
    val id: String?,
    val title: String?,
    val uploader: String?,
    val durationSec: Int?,
    val thumbnail: String?,
    val webpageUrl: String?,
    val formats: List<YtFormat> = emptyList(),
    val subtitles: List<YtSubtitle> = emptyList(),
    val isPlaylist: Boolean = false,
    val playlistTitle: String? = null,
    val entries: List<YtPlaylistEntry> = emptyList(),
    /** The page's description; on Instagram this is the post caption. */
    val description: String? = null,
)

/**
 * Parses yt-dlp's `-J` JSON (single video or playlist) into [YtVideoInfo].
 * Missing and null fields stay null/empty — yt-dlp omits plenty of them
 * depending on the site. Returns null when the text is not a JSON object.
 */
fun parseYtDlpJson(text: String): YtVideoInfo? {
    val root = MiniJson.parseObject(text) ?: return null
    val isPlaylist = root.jstr("_type") == "playlist" || root.jarr("entries") != null

    val formats = root.jarr("formats").orEmpty().mapNotNull { item ->
        val f = item.jobjOrNull() ?: return@mapNotNull null
        val id = f.jstr("format_id") ?: return@mapNotNull null
        YtFormat(
            formatId = id,
            ext = f.jstr("ext") ?: "",
            height = f.jnum("height")?.toInt(),
            width = f.jnum("width")?.toInt(),
            fps = f.jnum("fps"),
            vcodec = f.jstr("vcodec"),
            acodec = f.jstr("acodec"),
            fileSize = f.jlong("filesize") ?: f.jlong("filesize_approx"),
            exactSize = f.jlong("filesize") != null,
            tbr = f.jnum("tbr"),
            protocol = f.jstr("protocol"),
            note = f.jstr("format_note"),
            url = f.jstr("url"),
            headers = f.jobj("http_headers").orEmpty().mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap(),
        )
    }

    // Subtitles and automatic captions, merged by language.
    val subtitleExts = LinkedHashMap<String, LinkedHashSet<String>>()
    for (key in listOf("subtitles", "automatic_captions")) {
        val byLang = root.jobj(key) ?: continue
        for ((lang, variants) in byLang) {
            val exts = subtitleExts.getOrPut(lang) { LinkedHashSet() }
            (variants as? List<*>)?.forEach { variant ->
                variant.jobjOrNull()?.jstr("ext")?.let { exts.add(it) }
            }
        }
    }

    val entries = root.jarr("entries").orEmpty().mapIndexedNotNull { i, item ->
        val e = item.jobjOrNull() ?: return@mapIndexedNotNull null
        YtPlaylistEntry(
            index = i + 1,
            id = e.jstr("id"),
            title = e.jstr("title"),
            url = e.jstr("webpage_url") ?: e.jstr("url"),
        )
    }

    val thumbnail = root.jstr("thumbnail")
        ?: root.jarr("thumbnails").orEmpty()
            .mapNotNull { it.jobjOrNull() }
            .maxByOrNull { it.jnum("height") ?: 0.0 }
            ?.jstr("url")

    return YtVideoInfo(
        id = root.jstr("id"),
        title = root.jstr("title"),
        uploader = root.jstr("uploader") ?: root.jstr("channel"),
        durationSec = root.jnum("duration")?.toInt(),
        thumbnail = thumbnail,
        webpageUrl = root.jstr("webpage_url") ?: root.jstr("original_url"),
        formats = formats,
        subtitles = subtitleExts.map { (lang, exts) -> YtSubtitle(lang, exts.toList()) },
        isPlaylist = isPlaylist,
        playlistTitle = if (isPlaylist) root.jstr("title") else null,
        entries = entries,
        description = root.jstr("description"),
    )
}
