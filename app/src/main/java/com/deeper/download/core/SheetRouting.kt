package com.deeper.download.core

/** Where the media sheet should resolve one detected entry. Pure, so it is tested without a phone. */
enum class SheetRoute {
    /** The entry itself names a YouTube video: resolve it through the extractor. */
    YOUTUBE_ENTRY,

    /**
     * The page is a YouTube video page but the entry is a captured
     * `googlevideo` address: resolve the *page* through the extractor
     * instead of probing the captured address as if it were a file.
     * Captured playback addresses are ciphered, signed and short-lived;
     * a plain GET probe of one cannot download the video.
     */
    YOUTUBE_PAGE,

    /** An HLS playlist address: fetch and parse it as a playlist. */
    STREAM,

    /** Anything else: probe it as a file. */
    FILE,
}

object SheetRouting {

    /** True for addresses on `googlevideo.com` (YouTube's media servers), any subdomain. */
    fun isGoogleVideoUrl(rawUrl: String): Boolean {
        val text = rawUrl.trim()
        val afterScheme = when {
            text.startsWith("http://", ignoreCase = true) -> text.substring(7)
            text.startsWith("https://", ignoreCase = true) -> text.substring(8)
            else -> return false
        }
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfter('@').substringBefore(':').lowercase()
        return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    /**
     * Which resolver handles [entryUrl] found on the page at [pageUrl].
     * [isStream] is true when the entry was classified as a stream (an
     * `.m3u8` address). A `googlevideo` entry is only rerouted when the
     * page itself is a YouTube video page; on any other page it is probed
     * like any other file address.
     */
    fun route(pageUrl: String?, entryUrl: String, isStream: Boolean): SheetRoute = when {
        YoutubeUrls.isYouTubeVideoUrl(entryUrl) -> SheetRoute.YOUTUBE_ENTRY
        pageUrl != null && YoutubeUrls.isYouTubeVideoUrl(pageUrl) && isGoogleVideoUrl(entryUrl) ->
            SheetRoute.YOUTUBE_PAGE
        isStream -> SheetRoute.STREAM
        else -> SheetRoute.FILE
    }
}
