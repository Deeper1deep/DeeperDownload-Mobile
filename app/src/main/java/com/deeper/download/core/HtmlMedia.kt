package com.deeper.download.core

import java.net.URI

data class PageMedia(
    val title: String?,
    /** Candidate direct media links, best guess first. */
    val urls: List<String>,
    /** Playlist-style links (HLS/DASH) that cannot be saved as one file. */
    val streamUrls: List<String>,
)

/** Finds downloadable media links inside an HTML page without running any scripts. */
object HtmlMedia {
    private const val MAX_URLS = 20

    private val MEDIA_EXT = setOf(
        "mp4", "m4v", "webm", "mkv", "mov", "3gp", "flv", "avi",
        "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac",
    )
    private val STREAM_EXT = setOf("m3u8", "mpd")

    private val META_MEDIA_KEYS = setOf(
        "og:video", "og:video:url", "og:video:secure_url",
        "og:audio", "og:audio:url", "og:audio:secure_url",
        "twitter:player:stream",
    )

    private val TAG = Regex("""<(meta|video|audio|source|a|link)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>=`]+))""")
    private val TITLE = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ABSOLUTE_MEDIA = Regex(
        """https?://[^\s"'<>\\]+?\.(?:mp4|m4v|webm|mkv|mov|3gp|flv|avi|mp3|m4a|aac|ogg|opus|wav|flac|m3u8|mpd)(?![A-Za-z0-9])(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMERIC_ENTITY = Regex("""&#([xX][0-9a-fA-F]+|[0-9]+);""")
    private val SPACES = Regex("""\s+""")

    fun parse(html: String, baseUrl: String): PageMedia {
        val raw = ArrayList<String>()
        var ogTitle: String? = null
        var twitterTitle: String? = null

        for (match in TAG.findAll(html)) {
            val tag = match.groupValues[1].lowercase()
            val attrs = attributes(match.value)
            when (tag) {
                "meta" -> {
                    val key = (attrs["property"] ?: attrs["name"] ?: "").lowercase()
                    val content = attrs["content"]
                    if (content != null) {
                        when {
                            key == "og:title" -> ogTitle = content
                            key == "twitter:title" -> twitterTitle = content
                            key in META_MEDIA_KEYS -> raw += content
                        }
                    }
                }
                "video", "audio", "source" -> attrs["src"]?.let { raw += it }
                "a", "link" -> attrs["href"]?.let { href ->
                    val ext = extensionOf(href)
                    if (ext in MEDIA_EXT || ext in STREAM_EXT) raw += href
                }
            }
        }

        // Links inside scripts and JSON are often written with escaped slashes.
        val normalised = html
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
        ABSOLUTE_MEDIA.findAll(normalised).forEach { raw += it.value }

        val seen = LinkedHashSet<String>()
        val media = ArrayList<String>()
        val streams = ArrayList<String>()
        for (candidate in raw) {
            val absolute = resolve(baseUrl, unescape(candidate.trim())) ?: continue
            if (!seen.add(absolute)) continue
            if (extensionOf(absolute) in STREAM_EXT) streams += absolute else media += absolute
        }

        val title = (ogTitle ?: twitterTitle ?: TITLE.find(html)?.groupValues?.get(1))
            ?.let { unescape(it).replace(SPACES, " ").trim() }
            ?.takeIf { it.isNotEmpty() }

        return PageMedia(title, media.take(MAX_URLS), streams.take(MAX_URLS))
    }

    fun extensionOf(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('/', "")
            .substringAfterLast('.', "").lowercase()

    fun unescape(s: String): String {
        var r = s
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        r = NUMERIC_ENTITY.replace(r) { m ->
            val token = m.groupValues[1]
            val code = if (token[0] == 'x' || token[0] == 'X') token.substring(1).toIntOrNull(16) else token.toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        return r.replace("&amp;", "&")
    }

    private fun attributes(tag: String): Map<String, String> =
        ATTR.findAll(tag).associate { m ->
            val value = m.groups[2]?.value ?: m.groups[3]?.value ?: m.groupValues[4]
            m.groupValues[1].lowercase() to unescape(value)
        }

    private fun resolve(base: String, ref: String): String? = try {
        val resolved = URI(base).resolve(URI(ref.replace(" ", "%20")))
        if (resolved.scheme == "http" || resolved.scheme == "https") resolved.toString() else null
    } catch (e: Exception) {
        null
    }
}
