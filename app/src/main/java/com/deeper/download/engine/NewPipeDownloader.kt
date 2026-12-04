package com.deeper.download.engine

import com.deeper.download.core.ExtractorContext
import com.deeper.download.core.RequestContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException

/**
 * Runs NewPipe Extractor's HTTP calls on the app's own OkHttp client, so
 * extraction sends the browser's User-Agent and the client's network
 * interceptor adds the in-app browser's cookies per hop (HTTPS only, and
 * only to that hop's address — see `RequestContextInterceptor`).
 * Runs synchronously on the caller's thread: callers run extraction on the
 * I/O threads.
 *
 * Headers the extractor did set are copied verbatim and never replaced.
 * The video page context comes from [ExtractorContext], set by
 * `NewPipeYouTubeSource.fetch` for the duration of one extraction: the
 * request is always *tagged* with it and the interceptor applies the
 * watch URL as Referer and the context UA (when the extractor set no UA
 * of its own) — no `Origin`, because extractor requests are API-style.
 * When the extractor did set a Referer itself, the tag carries
 * `preserveCallerReferer`, so the interceptor keeps the extractor's
 * Referer verbatim ("extractor headers win") while still applying the
 * scoped UA (only when the extractor set none) and per-hop cookies.
 * The downloader itself sets no Referer or User-Agent in the tagged
 * case, so the interceptor is the single writer of those headers and
 * per-hop redirect behaviour stays consistent.
 *
 * When no scoped context is present (an extraction started without one),
 * the old fallback applies for YouTube addresses only: a Referer of the
 * YouTube root and the fixed browser User-Agent, when the extractor set
 * neither. `Origin` is never set here. The fallback host check requires
 * an exact `googlevideo.com` host or a `.googlevideo.com` suffix, so a
 * lookalike host such as `fakegooglevideo.com` never gets it.
 */
internal class NewPipeDownloader(private val client: OkHttpClient) : Downloader() {

    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        val headers = request.headers()
        headers.forEach { (name, values) -> values.forEach { builder.addHeader(name, it) } }
        val hasUserAgent = headers.keys.any { it.equals("User-Agent", ignoreCase = true) }
        val hasReferer = headers.keys.any { it.equals("Referer", ignoreCase = true) }
        val scoped = ExtractorContext.current
        if (scoped != null) {
            // Always tag with the scoped context, even when the extractor
            // set a Referer of its own: the tag's preserveCallerReferer
            // flag tells the interceptor to keep the extractor's Referer
            // verbatim while still applying the scoped UA (when the
            // extractor set none) and per-hop cookies (D19a).
            val tagContext = if (hasReferer) scoped.copy(preserveCallerReferer = true) else scoped
            builder.tag(RequestContext::class.java, tagContext)
        } else {
            // No scoped context: the old fallback for YouTube addresses
            // only.
            val host = request.url().toHttpUrlOrNull()?.host
            if (host != null && (host == "youtube.com" || host.endsWith(".youtube.com") || host == "googlevideo.com" || host.endsWith(".googlevideo.com"))) {
                if (!hasReferer) builder.header("Referer", "https://www.youtube.com/")
            }
            if (!hasUserAgent) builder.header("User-Agent", Http.USER_AGENT)
        }
        val body = request.dataToSend()
        when (request.httpMethod().uppercase()) {
            "POST" -> builder.post((body ?: ByteArray(0)).toRequestBody())
            "HEAD" -> builder.head()
            "GET" -> builder.get()
            else -> builder.method(request.httpMethod(), body?.toRequestBody())
        }
        val response = client.newCall(builder.build()).execute()
        return response.use {
            Response(
                it.code,
                it.message,
                it.headers.toMultimap(),
                it.body?.string().orEmpty(),
                it.request.url.toString(),
            )
        }
    }
}
