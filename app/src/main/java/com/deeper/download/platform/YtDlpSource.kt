package com.deeper.download.platform

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.deeper.download.core.BlockingGate
import com.deeper.download.core.YoutubeUrls
import com.deeper.download.core.buildYtChoices
import com.deeper.download.core.parseYtDlpJson
import com.deeper.download.core.instagramCaptionName
import com.deeper.download.core.titleFileName
import com.deeper.download.engine.Analysis
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.Io
import com.deeper.download.engine.VideoPageChoices
import com.deeper.download.engine.VideoSiteSource
import com.deeper.download.engine.VideoSites
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Reads video pages with yt-dlp (running inside the app through Chaquopy). It only lists the
 * files; the app's own downloader fetches them. Python starts on first use, so apps that never
 * open a video page pay nothing.
 */
class YtDlpSource(private val context: Context) : VideoSiteSource {

    override fun handles(url: String): Boolean = VideoSites.isKnown(url)

    override suspend fun choices(url: String): VideoPageChoices? {
        val text = call("info", url) ?: return null
        val info = parseYtDlpJson(text) ?: return null
        if (info.isPlaylist) return null
        val list = buildYtChoices(info.formats)
        if (list.isEmpty()) return null
        return VideoPageChoices(info.title, info.id, list, fileTitle = instagramCaptionName(url, info.description))
    }

    override suspend fun page(url: String): Analysis? {
        val found = choices(url) ?: return null
        val info = found
        val choices = found.choices
        val candidates = choices.map { c ->
            val ext = if (c.isStream) "ts" else c.extension.ifBlank { "mp4" }
            Candidate(
                url = c.url,
                fileName = titleFileName(info.fileTitle ?: info.title, info.id, ext, qualifier = c.label.ifBlank { null }),
                mimeType = null,
                sizeBytes = c.sizeBytes,
                announcesRanges = false,
                validator = null,
                isStream = c.isStream,
                referer = url,
                audioUrl = c.audioUrl,
                headers = c.headers,
            )
        }.distinctBy { it.fileName }
        val mp3 = candidates.firstOrNull { it.category == com.deeper.download.core.FileCategory.AUDIO }?.let {
            it.copy(fileName = titleFileName(info.title, info.id, "mp3", qualifier = "mp3"), toMp3 = true)
        }
        return Analysis(url, info.title, candidates + listOfNotNull(mp3), isPage = true)
    }

    override suspend fun playlist(url: String): Analysis? {
        val text = call("playlist", url) ?: return null
        val info = parseYtDlpJson(text) ?: return null
        val candidates = info.entries.mapNotNull { e ->
            val entryUrl = e.url?.takeIf { it.startsWith("http") }
                ?: e.id?.takeIf { YoutubeUrls.isYouTubeUrl(url) }?.let { YoutubeUrls.canonicalWatchUrl(it) }
                ?: return@mapNotNull null
            Candidate(
                url = entryUrl,
                fileName = titleFileName(e.title, e.id, "mp4"),
                mimeType = null,
                sizeBytes = -1,
                announcesRanges = false,
                validator = null,
                referer = url,
                resolveLater = true,
            )
        }
        if (candidates.isEmpty()) return null
        return Analysis(url, info.playlistTitle ?: info.title, candidates, isPage = true)
    }

    /** Null when the page cannot be read: no extractor for it, an error, or no answer in time. */
    private suspend fun call(function: String, url: String): String? = try {
        withTimeoutOrNull(TIMEOUT_MS) {
            gate.run {
                synchronized(YtDlpSource::class.java) {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                }
                val cache = File(context.cacheDir, "ytdlp").apply { mkdirs() }.absolutePath
                Python.getInstance().getModule("deeper_video").callAttr(function, url, cache)?.toString()
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        null
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L

        /** Two readers at once at most: each one can use tens of megabytes. */
        val gate = BlockingGate(2, Io.dispatcher)
    }
}
