package com.deeper.download.core

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Turns whatever the server or the page gives us into a safe local file name. */
object FileNames {
    private const val MAX_LENGTH = 120
    private val ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val SPACES = Regex("""\s+""")

    private val MIME_TO_EXT = mapOf(
        "video/mp4" to "mp4",
        "video/webm" to "webm",
        "video/x-matroska" to "mkv",
        "video/quicktime" to "mov",
        "video/3gpp" to "3gp",
        "video/x-flv" to "flv",
        "video/mpeg" to "mpg",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/aac" to "aac",
        "audio/ogg" to "ogg",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/webm" to "weba",
        "audio/flac" to "flac",
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/vnd.android.package-archive" to "apk",
        "application/x-7z-compressed" to "7z",
        "application/x-rar-compressed" to "rar",
        "text/plain" to "txt",
    )

    private val KNOWN_EXT: Set<String> = MIME_TO_EXT.values.toSet() +
        setOf("m4v", "ts", "wmv", "avi", "opus", "jpeg", "tar", "gz", "docx", "xlsx", "pptx", "iso", "exe", "mpeg")

    /** Extensions that only describe how a page was served, never what the file is. */
    private val SERVER_EXT = setOf("php", "asp", "aspx", "jsp", "cgi", "ashx", "do", "html", "htm", "action")

    fun sanitize(raw: String?): String {
        var s = (raw ?: "")
            .replace(ILLEGAL, "_")
            .replace(SPACES, " ")
            .trim()
            .trim('.', ' ')
        if (s.isEmpty() || s.all { it == '_' }) return "download"
        if (s.length > MAX_LENGTH) {
            val dot = s.lastIndexOf('.')
            val ext = if (dot > 0 && s.length - dot <= 10) s.substring(dot) else ""
            s = s.take(MAX_LENGTH - ext.length).trimEnd('.', ' ') + ext
        }
        return s
    }

    /** Reads `filename*=UTF-8''...` (RFC 5987) first, then plain `filename=`. */
    fun fromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            val charset = runCatching {
                Charset.forName(m.groupValues[1].trim().ifEmpty { "UTF-8" })
            }.getOrDefault(Charsets.UTF_8)
            percentDecode(m.groupValues[2].trim().trim('"'), charset)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        Regex("""filename\s*=\s*("([^"]*)"|[^;]+)""", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            val quoted = m.groups[2]?.value
            val value = (quoted ?: m.groupValues[1]).trim().trim('"')
            if (value.isNotEmpty()) return value
        }
        return null
    }

    fun fromUrl(url: String): String? {
        val path = url.substringAfter("://", url)
            .substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
        val segment = path.trimEnd('/').substringAfterLast('/')
        if (segment.isEmpty()) return null
        return percentDecode(segment, Charsets.UTF_8) ?: segment
    }

    fun extensionForMime(mime: String?): String? =
        mime?.substringBefore(';')?.trim()?.lowercase()?.let { MIME_TO_EXT[it] }

    fun ensureExtension(name: String, mime: String?): String {
        val wanted = extensionForMime(mime)
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0) name.substring(dot + 1).lowercase() else ""
        return when {
            ext in KNOWN_EXT -> name
            wanted == null -> name
            ext in SERVER_EXT -> name.substring(0, dot) + "." + wanted
            else -> "$name.$wanted"
        }
    }

    /** Picks the best name: Content-Disposition, then the URL, then the page title. */
    fun resolve(contentDisposition: String?, url: String, mime: String?, fallbackTitle: String? = null): String {
        val base = fromContentDisposition(contentDisposition)
            ?: fromUrl(url)?.takeIf { it.isNotBlank() }
            ?: fallbackTitle
            ?: "download"
        return ensureExtension(sanitize(base), mime)
    }

    /** A readable name built from a page title; the extension comes from the content type or the link. */
    fun fromTitle(title: String, url: String, mime: String?): String {
        val base = sanitize(title)
        val urlExt = HtmlMedia.extensionOf(url).takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } }
        val ext = extensionForMime(mime) ?: urlExt ?: return base
        return if (base.lowercase().endsWith(".$ext")) base else "$base.$ext"
    }

    private fun percentDecode(s: String, charset: Charset): String? {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%') {
                if (i + 2 >= s.length) return null
                val byte = s.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
                out.write(byte)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return String(out.toByteArray(), charset)
    }
}
