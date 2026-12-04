package com.deeper.download.core

enum class MediaKind { VIDEO, AUDIO, STREAM }

/** Decides, from a URL or content type alone, whether something looks like a downloadable media file. */
object MediaSniffer {
    private val VIDEO = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp")
    private val AUDIO = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    private val STREAM = setOf("m3u8", "mpd")

    private val PLATFORM_HOSTS = setOf(
        "youtube.com", "youtu.be", "tiktok.com", "instagram.com", "facebook.com", "fb.watch", "x.com", "twitter.com", "reddit.com",
    )

    fun extensionOf(url: String): String =
        url.substringBefore('#').substringBefore('?').substringAfterLast('/', "").substringAfterLast('.', "").lowercase()

    fun kindOfUrl(url: String): MediaKind? {
        val ext = extensionOf(url)
        return when (ext) {
            in VIDEO -> MediaKind.VIDEO
            in AUDIO -> MediaKind.AUDIO
            in STREAM -> MediaKind.STREAM
            else -> null
        }
    }

    fun kindOfMime(mime: String?): MediaKind? {
        val m = mime?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when {
            m.startsWith("video/") -> MediaKind.VIDEO
            m.startsWith("audio/") -> MediaKind.AUDIO
            m == "application/vnd.apple.mpegurl" || m == "application/x-mpegurl" || m == "application/dash+xml" -> MediaKind.STREAM
            else -> null
        }
    }

    /** Sites whose videos need a dedicated extraction engine; a plain page scan cannot download from them. */
    fun isPlatformHost(host: String?): Boolean = host != null && HostRules.matches(host, PLATFORM_HOSTS)
}
