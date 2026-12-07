package com.deeper.download.engine

import com.deeper.download.core.YtChoice
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Reads a video page (or playlist) of a known video site and lists what can be downloaded from it. */
interface VideoSiteSource {
    /** True for pages of sites this source knows how to read. */
    fun handles(url: String): Boolean

    /** The files of one video page, best first; null when nothing could be read. */
    suspend fun page(url: String): Analysis?

    /** The title and the raw choices of one video page, best first; null when nothing could be read. */
    suspend fun choices(url: String): VideoPageChoices?

    /** The entries of a playlist page, each a candidate that is resolved when its download starts. */
    suspend fun playlist(url: String): Analysis?
}

/** Sites whose video pages are handed to the video-page reader first. YouTube has its own reader. */
object VideoSites {
    private val hosts = listOf(
        "facebook.com", "fb.watch", "instagram.com", "tiktok.com", "twitter.com", "x.com",
        "vimeo.com", "dailymotion.com", "twitch.tv", "reddit.com", "soundcloud.com",
        "pinterest.com", "threads.net", "snapchat.com", "linkedin.com", "bilibili.com",
        "rumble.com", "ok.ru", "vk.com", "streamable.com",
    )

    fun isKnown(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return hosts.any { host == it || host.endsWith(".$it") }
    }
}

/** What yt-dlp found on one video page. */
data class VideoPageChoices(
    val title: String?,
    val id: String?,
    val choices: List<YtChoice>,
    /** The name to give the video files when it differs from [title] (an Instagram caption); null otherwise. */
    val fileTitle: String? = null,
)
