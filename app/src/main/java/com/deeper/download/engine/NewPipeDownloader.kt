package com.deeper.download.engine

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException

/**
 * Runs NewPipe Extractor's HTTP calls on the app's own OkHttp client, so
 * extraction sends the same browser User-Agent as the rest of the app and
 * the client's network interceptor adds the in-app browser's cookies for
 * each address (redirects included, and only to that address — see
 * DeeperApp). Runs synchronously on the caller's thread: callers run
 * extraction on the I/O threads.
 *
 * Two headers the extractor does not set itself are added for YouTube
 * addresses only: a Referer of the watch page, and the app's browser
 * User-Agent when the request carries none. Headers the extractor did set
 * are never replaced.
 */
internal class NewPipeDownloader(private val client: OkHttpClient) : Downloader() {

    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        val headers = request.headers()
        headers.forEach { (name, values) -> values.forEach { builder.addHeader(name, it) } }
        val hasUserAgent = headers.keys.any { it.equals("User-Agent", ignoreCase = true) }
        val hasReferer = headers.keys.any { it.equals("Referer", ignoreCase = true) }
        val host = request.url().toHttpUrlOrNull()?.host
        if (host != null && (host == "youtube.com" || host.endsWith(".youtube.com") || host.endsWith("googlevideo.com"))) {
            if (!hasReferer) builder.header("Referer", "https://www.youtube.com/")
        }
        if (!hasUserAgent) builder.header("User-Agent", Http.USER_AGENT)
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
