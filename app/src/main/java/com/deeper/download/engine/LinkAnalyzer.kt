package com.deeper.download.engine

import com.deeper.download.core.DashProblem
import com.deeper.download.core.FileCategories
import com.deeper.download.core.FileCategory
import com.deeper.download.core.FileNames
import com.deeper.download.core.HtmlMedia
import com.deeper.download.core.RequestContext
import com.deeper.download.core.YouTubeDownloadOption
import com.deeper.download.core.YouTubeFormats
import com.deeper.download.core.YouTubeQualityList
import com.deeper.download.core.YoutubeUrls
import com.deeper.download.core.dashChoices
import com.deeper.download.core.dashProblem
import com.deeper.download.core.dashVariantUrl
import com.deeper.download.core.isValidLink
import com.deeper.download.core.pairVideoWithAudio
import com.deeper.download.core.titleFileName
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
import org.schabi.newpipe.extractor.exceptions.ExtractionException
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
    /** [url] is a video page; the file itself is picked when the download starts (playlist entries). */
    val resolveLater: Boolean = false,
    /** Headers the file's server needs (user agent, referer, cookies from the page reader). */
    val headers: Map<String, String> = emptyMap(),
    /** Turn the downloaded sound into an MP3 (ffmpeg). */
    val toMp3: Boolean = false,
    /** Keep only this part of the file (milliseconds; end 0 = to the end). */
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    /**
     * Paired YouTube downloads only: the second (audio) stream's URL,
     * the merged output container, the stable quality key and the page
     * the quality came from. Null for ordinary single-file candidates.
     * [audioFileName] is the audio leg's name when the caller supplied
     * one; the engine derives temp files from the download id when null.
     */
    val audioUrl: String? = null,
    val audioFileName: String? = null,
    val mergeContainer: String? = null,
    val sourceKey: String? = null,
    val sourcePage: String? = null,
    /** Human quality label (`720p`, `128 kbps`…) for YouTube quality choices; null for every other candidate. */
    val qualityLabel: String? = null,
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
    /**
     * [UNAVAILABLE] — the page exists but its video cannot be downloaded
     * anonymously (age-restricted, private, paid, geo-blocked, or
     * sign-in/bot-check). [PLAYLIST] — a YouTube playlist link, which the
     * app does not expand yet. [PROTECTED] — DRM; [LIVE] and [MULTI_PERIOD]
     * — DASH forms that cannot be saved as one complete file.
     */
    enum class Kind { INVALID_LINK, NETWORK, HTTP, NO_MEDIA, STREAM_ONLY, UNAVAILABLE, PLAYLIST, PROTECTED, LIVE, MULTI_PERIOD }
}

/** Looks at a link and works out which files can be downloaded from it. */
class LinkAnalyzer(
    private val client: OkHttpClient,
    /** Replaced by a fake in tests; the default extracts YouTube links with NewPipe Extractor. */
    private val youTube: YouTubeStreamSource = NewPipeYouTubeSource(client),
    /** Total time allowed for one extraction before it is abandoned (D35). */
    private val extractionTimeoutMs: Long = EXTRACTION_TIMEOUT_MS,
    /** Reads pages of known video sites (and playlists) with yt-dlp; null in private tabs and tests. */
    private val videoSites: VideoSiteSource? = null,
    /** Device SDK for the quality list's merge-support gates; injectable so SDK-gated rows are testable without a phone. */
    private val sdkInt: Int = android.os.Build.VERSION.SDK_INT,
) {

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

    suspend fun analyze(rawUrl: String, headers: Map<String, String> = emptyMap()): Analysis =
        analyze(rawUrl, if (headers.isEmpty()) null else RequestContext.fromHeaders(headers))

    /**
     * Looks at a link with a real [RequestContext] (D33): the probe tag
     * carries the caller's incognito flag, `sendOrigin` choice and page
     * URL intact, instead of rebuilding them lossily from a header map.
     * Pass an explicit context with `pageUrl = null` for a no-page
     * context (Add-Link), so probes never inherit a page they did not
     * come from. A null context means "no page context at all" (the
     * interceptor then applies only the snapshot UA).
     */
    suspend fun analyze(rawUrl: String, context: RequestContext?): Analysis {
        val url = rawUrl.trim()
        if (!isValidLink(url) || url.toHttpUrlOrNull() == null) {
            throw AnalysisException(AnalysisException.Kind.INVALID_LINK)
        }
        // YouTube watch pages carry no literal file links, so the generic
        // HTML probe below can never find their streams. Extract them
        // before probing anything.
        if (YoutubeUrls.isYouTubeVideoUrl(url)) return analyzeYouTube(url)
        if (YoutubeUrls.isPlaylistOnlyUrl(url)) {
            val list = try {
                videoSites?.playlist(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            return list ?: throw AnalysisException(AnalysisException.Kind.PLAYLIST)
        }
        if (videoSites != null && videoSites.handles(url)) {
            // A known video site: yt-dlp first; when it cannot read the page, the usual page scan runs.
            val read = try {
                videoSites.page(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (read != null && read.candidates.isNotEmpty()) return read
        }
        val first = probe(url, readHtml = true, context = context)
        if (!first.isHtml) {
            if (isDash(first.mime, first.url)) return analyzeDash(url, null, context)
            if (isStream(first.mime, first.url)) throw AnalysisException(AnalysisException.Kind.STREAM_ONLY)
            return Analysis(url, null, listOf(toCandidate(first, null)), isPage = false)
        }

        val page = HtmlMedia.parse(first.html.orEmpty(), first.url)
        val probes = coroutineScope {
            page.urls.take(MAX_PROBES).map { u -> async { safeProbe(u, context) } }.awaitAll()
        }
        val media = probes.filterNotNull().filter { isDownloadableMedia(it) }
        val titleForName = if (media.size == 1) page.title else null
        val candidates = media
            .map { toCandidate(it, titleForName) }
            .distinctBy { it.url }
            .sortedByDescending { it.sizeBytes }

        if (candidates.isEmpty()) {
            page.streamUrls.firstOrNull { isDash(null, it) }?.let { return analyzeDash(it, page.title, context) }
            val kind = if (page.streamUrls.isNotEmpty()) AnalysisException.Kind.STREAM_ONLY else AnalysisException.Kind.NO_MEDIA
            throw AnalysisException(kind)
        }
        return Analysis(url, page.title, candidates, isPage = true)
    }

    private fun isDash(mime: String?, url: String): Boolean =
        mime == "application/dash+xml" || HtmlMedia.extensionOf(url) == "mpd"

    /** A DASH manifest: one candidate per quality; the download engine fetches and joins the tracks. */
    private suspend fun analyzeDash(url: String, pageTitle: String?, context: RequestContext?): Analysis {
        val manifest = try {
            fetchDashManifest(client, url, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SegmentedDownloader.HttpStatusException) {
            throw AnalysisException(AnalysisException.Kind.HTTP, e.code, e)
        } catch (e: HlsDownloader.UnsupportedStreamException) {
            throw AnalysisException(AnalysisException.Kind.NO_MEDIA, cause = e)
        } catch (e: IOException) {
            throw AnalysisException(AnalysisException.Kind.NETWORK, cause = e)
        }
        when (dashProblem(manifest)) {
            DashProblem.PROTECTED -> throw AnalysisException(AnalysisException.Kind.PROTECTED)
            DashProblem.LIVE -> throw AnalysisException(AnalysisException.Kind.LIVE)
            DashProblem.MULTI_PERIOD -> throw AnalysisException(AnalysisException.Kind.MULTI_PERIOD)
            DashProblem.EMPTY -> throw AnalysisException(AnalysisException.Kind.NO_MEDIA)
            null -> Unit
        }
        val title = pageTitle
            ?: url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        val candidates = dashChoices(manifest).map { choice ->
            Candidate(
                url = dashVariantUrl(url, choice.key),
                fileName = titleFileName(title, null, choice.extension, qualifier = choice.label),
                mimeType = choice.mimeType,
                sizeBytes = choice.estimatedBytes,
                announcesRanges = false,
                validator = null,
                isStream = true,
                referer = context?.pageUrl,
                isPrivate = context?.incognito == true,
                sourceKey = choice.key,
                qualityLabel = choice.label,
            )
        }
        if (candidates.isEmpty()) throw AnalysisException(AnalysisException.Kind.NO_MEDIA)
        return Analysis(url, title, candidates, isPage = true)
    }

    /**
     * A YouTube video: the quality list ([YouTubeQualityList]) decides
     * the choices — combined streams downloaded directly, picture-only
     * streams paired with audio and merged by the engine, exactly one
     * audio-only option. Picture-only streams are no longer dropped
     * here: a paired option is a complete download, and a picture-only
     * stream with no compatible audio produces no row at all (the
     * quality list hides it). Only when the quality list is empty (and
     * no HLS presentation exists) is the result `NO_MEDIA`. An ongoing
     * live broadcast is reported as stream-only: the engine has no live
     * support. A finished replay (including a just-ended `POST_LIVE`
     * stream) is not rejected for its live history: when extraction
     * finds no direct video stream at all, the HLS playlist is offered
     * as well, so the existing HLS downloader can take it — and when
     * only sound-only streams exist, the HLS presentation is offered
     * alongside them instead of leaving an audio-only download as the
     * only "video" choice.
     */
    private suspend fun analyzeYouTube(url: String): Analysis {
        // The extractor is always given the canonical watch address, whatever
        // form the link arrived in (Shorts, youtu.be, a watch URL carrying
        // playlist/index parameters). The canonical address is also the
        // Referer the download candidates carry.
        val canonicalUrl = YoutubeUrls.videoId(url)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: url
        val video = try {
            // Bounded extraction (D35): a hung extractor call must not
            // hang the sheet/Add-Link flow past the total timeout.
            youTube.fetchBounded(canonicalUrl, extractionTimeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw AnalysisException(AnalysisException.Kind.NETWORK, cause = e)
        } catch (e: YouTubeUnavailableException) {
            throw AnalysisException(AnalysisException.Kind.UNAVAILABLE, cause = e)
        } catch (e: ExtractionException) {
            throw AnalysisException(AnalysisException.Kind.NO_MEDIA, cause = e)
        }
        if (video.isLive) throw AnalysisException(AnalysisException.Kind.STREAM_ONLY)
        val presentation = YouTubeFormats.presentation(video)
        val options = YouTubeQualityList.buildQualityList(video, sdkInt)
        val mp3 = options.filter { it.isAudioOnly }.maxByOrNull { it.bitrate }?.let { best ->
            listOf(
                toYouTubeCandidate(best, video.title, canonicalUrl).copy(
                    fileName = titleFileName(video.title, null, "mp3", qualifier = "mp3"),
                    mimeType = "audio/mpeg",
                    toMp3 = true,
                ),
            )
        }.orEmpty()
        val candidates = options
            .map { toYouTubeCandidate(it, video.title, canonicalUrl) }
            .distinctBy { it.url } + mp3
        val hls = if (YouTubeFormats.needsHlsPresentation(presentation)) {
            listOf(
                Candidate(
                    url = presentation.hlsUrl!!,
                    fileName = titleFileName(video.title, null, "ts"),
                    mimeType = "video/mp2t",
                    sizeBytes = -1,
                    announcesRanges = false,
                    validator = null,
                    isStream = true,
                    referer = canonicalUrl,
                ),
            )
        } else {
            emptyList()
        }
        val all = candidates + hls
        if (all.isEmpty()) throw AnalysisException(AnalysisException.Kind.NO_MEDIA)
        return Analysis(url, video.title, all, isPage = true)
    }

    private fun toYouTubeCandidate(
        option: YouTubeDownloadOption,
        title: String?,
        pageUrl: String,
    ): Candidate {
        val name = titleFileName(title, null, option.extension, qualifier = option.label.ifBlank { null })
        return Candidate(
            url = option.url,
            fileName = name,
            mimeType = option.mimeType,
            sizeBytes = option.estimatedBytes,
            announcesRanges = false,
            validator = null,
            isStream = false,
            referer = pageUrl,
            audioUrl = option.audioUrl,
            mergeContainer = option.mergeContainer,
            sourceKey = option.sourceKey,
            sourcePage = pageUrl,
            qualityLabel = option.label.ifBlank { null },
        )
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

    private suspend fun safeProbe(url: String, context: RequestContext?): Probe? = try {
        probe(url, readHtml = false, context = context)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun safeProbe(url: String, headers: Map<String, String>): Probe? =
        safeProbe(url, if (headers.isEmpty()) null else RequestContext.fromHeaders(headers))

    private suspend fun probe(url: String, readHtml: Boolean, context: RequestContext?): Probe {
        // A real context is carried as a request tag and the interceptor
        // derives Referer/Origin/UA/cookies per hop. Materialising a
        // header map on the request would freeze the page URL as Referer
        // for every redirect hop and CDN host, and would drop the
        // incognito flag and sendOrigin choice (D33).
        val builder = Request.Builder().url(url)
        if (context != null) builder.tag(RequestContext::class.java, context)
        val request = builder.build()
        try {
            return client.newCall(request).executeCancellable { resp -> readProbe(resp, readHtml) }
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) throw CancellationException("cancelled")
            throw AnalysisException(AnalysisException.Kind.NETWORK, cause = e)
        }
    }

    private suspend fun probe(url: String, readHtml: Boolean, headers: Map<String, String>): Probe =
        probe(url, readHtml, if (headers.isEmpty()) null else RequestContext.fromHeaders(headers))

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
