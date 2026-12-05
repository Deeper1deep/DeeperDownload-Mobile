package com.deeper.download.core

/**
 * Recognises YouTube video, Shorts, live and playlist links, and pulls the
 * video id out of them. Pure, so it is tested without a phone and shared by
 * the link analyser and the browser's media capture.
 *
 * A video link is any YouTube address that names one video: a watch page
 * (`/watch?v=…`), a Short (`/shorts/…`), a short link (`youtu.be/…`), an
 * embed (`/embed/…`), a legacy `/v/…` link, or a live page (`/live/…`).
 * Channel, search, home and playlist pages name no single video and are
 * not video links, even when a playlist address also carries a `list=`
 * parameter — a playlist on its own is [isPlaylistOnlyUrl].
 */
object YoutubeUrls {

    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /** True for any address on a YouTube host, video or not. */
    fun isYouTubeUrl(rawUrl: String): Boolean = hostOf(rawUrl) != null

    /** True when the address names one video (see the class comment). */
    fun isYouTubeVideoUrl(rawUrl: String): Boolean = videoId(rawUrl) != null

    /**
     * True for a playlist address with no video in it (`/playlist?list=…` or
     * a watch page whose `v=` parameter is missing). Playlists are detected
     * so the analyser can say so instead of failing with a generic error.
     */
    fun isPlaylistOnlyUrl(rawUrl: String): Boolean {
        if (hostOf(rawUrl) == null || videoId(rawUrl) != null) return false
        return queryParams(rawUrl)["list"]?.isNotBlank() == true
    }

    /** True for a `/live/…` address. Whether the video is actually live is decided by the extractor. */
    fun isLiveUrl(rawUrl: String): Boolean {
        if (hostOf(rawUrl) == null) return false
        return pathOf(rawUrl).removePrefix("/").split('/').let { parts ->
            parts.size >= 2 && parts[0] == "live" && VIDEO_ID.matches(parts[1])
        }
    }

    /** The 11-character video id, or null when the address names no video. */
    fun videoId(rawUrl: String): String? {
        if (hostOf(rawUrl) == null) return null
        val path = pathOf(rawUrl)
        val params = queryParams(rawUrl)
        val fromPath = when {
            hostOf(rawUrl) == "youtu.be" -> path.removePrefix("/").substringBefore('/')
            path.startsWith("/shorts/") -> path.removePrefix("/shorts/").substringBefore('/')
            path.startsWith("/embed/") -> path.removePrefix("/embed/").substringBefore('/')
            path.startsWith("/live/") -> path.removePrefix("/live/").substringBefore('/')
            path.startsWith("/v/") -> path.removePrefix("/v/").substringBefore('/')
            else -> null
        }
        val candidate = fromPath ?: params["v"]
        return candidate?.takeIf { VIDEO_ID.matches(it) }
    }

    /** The one watch address the extractor is always given for a video, whatever form the link arrived in. */
    fun canonicalWatchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

    private fun hostOf(rawUrl: String): String? {
        val text = rawUrl.trim()
        val afterScheme = when {
            text.startsWith("http://", ignoreCase = true) -> text.substring(7)
            text.startsWith("https://", ignoreCase = true) -> text.substring(8)
            else -> return null
        }
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfter('@').substringBefore(':').lowercase()
        return when {
            host == "youtube.com" || host.endsWith(".youtube.com") -> host
            host == "youtu.be" -> host
            host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> host
            else -> null
        }
    }

    private fun pathOf(rawUrl: String): String {
        val text = rawUrl.trim().substringAfter("://")
        val afterHost = text.substringAfter('/', "")
        return "/$afterHost".substringBefore('?').substringBefore('#')
    }

    private fun queryParams(rawUrl: String): Map<String, String> {
        val query = rawUrl.trim().substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return emptyMap()
        val params = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val key = pair.substringBefore('=')
            if (key !in params) params[key] = pair.substringAfter('=', "")
        }
        return params
    }
}
