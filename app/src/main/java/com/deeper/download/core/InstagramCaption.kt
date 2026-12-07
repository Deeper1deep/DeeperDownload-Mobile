package com.deeper.download.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val MAX_CAPTION_NAME = 100
private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")

/** True for instagram.com pages (and subdomains). */
fun isInstagramUrl(url: String): Boolean {
    val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
    return host == "instagram.com" || host.endsWith(".instagram.com")
}

/**
 * The file name stem for an Instagram video: its caption, on one line and at most [MAX_CAPTION_NAME] characters.
 * Null when [url] is not an Instagram page or the caption holds nothing usable, so callers fall back to the
 * name they used before. The result still goes through titleFileName (illegal characters, extension, length,
 * uniqueness), which is why nothing is escaped here beyond making dots harmless.
 */
fun instagramCaptionName(url: String, caption: String?): String? {
    if (!isInstagramUrl(url)) return null
    var text = caption?.replace(Regex("\\s+"), " ")?.trim() ?: return null
    val dot = text.lastIndexOf('.')
    if (dot > 0 && text.substring(dot + 1).lowercase() in VIDEO_EXTENSIONS) text = text.substring(0, dot)
    // titleFileName treats a short trailing ".xyz" as an extension; in a caption a dot is just punctuation.
    text = text.replace('.', ' ').replace(Regex(" {2,}"), " ").trim()
    if (text.length > MAX_CAPTION_NAME) text = text.take(MAX_CAPTION_NAME).trimEnd()
    val usable = cleanFileName(text)
    return usable.takeIf { it.isNotBlank() && it.any { ch -> ch.isLetterOrDigit() } }?.let { text }
}
