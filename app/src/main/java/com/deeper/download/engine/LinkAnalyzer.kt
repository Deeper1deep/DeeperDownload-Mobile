package com.deeper.download.engine

import com.deeper.download.core.FileCategories
import com.deeper.download.core.FileCategory
import com.deeper.download.core.FileNames
import com.deeper.download.core.HtmlMedia
import com.deeper.download.core.isValidLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset

/** One file the user can choose to download. */
data class Candidate(
    val url: String,
    val fileName: String,
    val mimeType: String?,
    /** -1 when unknown. */
    val sizeBytes: Long,
    /** True only when the server announced `Accept-Ranges: bytes`. */
    val announcesRanges: Boolean,
    val validator: String?,
    /** A playlist of pieces (HLS) that is downloaded piece by piece and joined. */
    val isStream: Boolean = false,
    /** Page the file was found on; some servers only answer requests that say where they came from. */
    val referer: String? = null,
    /** Found in a private tab: downloaded without any cookies from the normal profile. */
    val isPrivate: Boolean = false,
) {
    val category: FileCategory get() = FileCategories.of(fileName, mimeType)
}

data class Analysis(
    val sourceUrl: String,
    val title: String?,
    val candidates: List<Candidate>,
    /** True when the link was a web page and the files were found inside it. */
    val isPage: Boolean,
)

class AnalysisException(val kind: Kind, val httpCode: Int = 0, cause: Throwable? = null) :
    Exception("${kind.name} $httpCode", cause) {
    enum class Kind { INVALID_LINK, NETWORK, HTTP, NO_MEDIA, STREAM_ONLY }
}

/** Looks at a link and works out which files can be downloaded from it. */
class LinkAnalyzer(private val client: OkHttpClient) {

    private class Probe(
        val url: String,
        val mime: String?,
        val length: Long,
        val disposition: String?,
        val announcesRanges: Boolean,
        val validator: String?,
        val isHtml: Boolean,
        val html: String?,
    )

    suspend fun analyze(rawUrl: String, headers: Map<String, String> = emptyMap()): Analysis {
        val url = rawUrl.trim()
        if (!isValidLink(url) || url.toHttpUrlOrNull() == null) {
            throw AnalysisException(AnalysisException.Kind.INVALID_LINK)
        }
        val first = probe(url, readHtml = true, headers = headers)
        if (!first.isHtml) {
            if (isStream(first.mime, first.url)) throw AnalysisException(AnalysisException.Kind.STREAM_ONLY)
            return Analysis(url, null, listOf(toCandidate(first, null)), isPage = false)
        }

        val page = HtmlMedia.parse(first.html.orEmpty(), first.url)
        val probes = coroutineScope {
            page.urls.take(MAX_PROBES).map { u -> async { safeProbe(u, headers) } }.awaitAll()
        }
        val media = probes.filterNotNull().filter { isDownloadableMedia(it) }
        val titleForName = if (media.size == 1) page.title else null
        val candidates = media
            .map { toCandidate(it, titleForName) }
            .distinctBy { it.url }
            .sortedByDescending { it.sizeBytes }

        if (candidates.isEmpty()) {
            val kind = if (page.streamUrls.isNotEmpty()) AnalysisException.Kind.STREAM_ONLY else AnalysisException.Kind.NO_MEDIA
            throw AnalysisException(kind)
        }
        return Analysis(url, page.title, candidates, isPage = true)
    }

    private fun toCandidate(p: Probe, title: String?): Candidate {
        val name = if (p.disposition == null && title != null) {
            FileNames.fromTitle(title, p.url, p.mime)
        } else {
            FileNames.resolve(p.disposition, p.url, p.mime)
        }
        return Candidate(p.url, name, p.mime, p.length, p.announcesRanges, p.validator)
    }

    private fun isStream(mime: String?, url: String): Boolean {
        val ext = HtmlMedia.extensionOf(url)
        return ext == "m3u8" || ext == "mpd" ||
            mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl" || mime == "application/dash+xml"
    }

    private fun isDownloadableMedia(p: Probe): Boolean {
        if (p.isHtml || isStream(p.mime, p.url)) return false
        val mime = p.mime ?: return false
        return mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime == "application/octet-stream" || mime == "binary/octet-stream"
    }

    private suspend fun safeProbe(url: String, headers: Map<String, String>): Probe? = try {
        probe(url, readHtml = false, headers = headers)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun probe(url: String, readHtml: Boolean, headers: Map<String, String>): Probe {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        try {
            return client.newCall(request).executeCancellable { resp -> readProbe(resp, readHtml) }
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) throw CancellationException("cancelled")
            throw AnalysisException(AnalysisException.Kind.NETWORK, cause = e)
        }
    }

    private fun readProbe(resp: Response, readHtml: Boolean): Probe {
        if (!resp.isSuccessful) throw AnalysisException(AnalysisException.Kind.HTTP, resp.code)
        val contentType = resp.header("Content-Type")
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val isHtml = mime == "text/html" || mime == "application/xhtml+xml"
        val html = if (isHtml && readHtml) {
            resp.body?.let { decode(readLimited(it.byteStream()), contentType) }
        } else {
            null
        }
        val etag = resp.header("ETag")
        return Probe(
            url = resp.request.url.toString(),
            mime = mime,
            length = resp.body?.contentLength() ?: -1L,
            disposition = resp.header("Content-Disposition"),
            announcesRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
            validator = if (etag != null && !etag.startsWith("W/")) etag else resp.header("Last-Modified"),
            isHtml = isHtml,
            html = html,
        )
    }

    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < MAX_HTML_BYTES) {
            val n = input.read(buf, 0, minOf(buf.size, MAX_HTML_BYTES - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray, contentType: String?): String {
        val charsetRegex = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
        val declared = contentType?.let { charsetRegex.find(it)?.groupValues?.get(1) }
            ?: charsetRegex.find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val charset = runCatching { Charset.forName(declared ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
        return String(bytes, charset)
    }

    private companion object {
        const val MAX_PROBES = 8
        const val MAX_HTML_BYTES = 2 * 1024 * 1024
    }
}
