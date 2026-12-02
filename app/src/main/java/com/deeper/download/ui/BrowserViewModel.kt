package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.browser.MediaKind
import com.deeper.download.core.FileNames
import com.deeper.download.deeperApp
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.HlsPlaylist
import com.deeper.download.engine.Io
import com.deeper.download.engine.LinkAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/** One quality level of a stream, ready to show. [estimatedBytes] is -1 when unknown. */
data class StreamVariant(val url: String, val label: String, val estimatedBytes: Long, val separateAudio: Boolean)

/** What the app has learned about one detected item. */
sealed interface MediaInfo {
    data object Loading : MediaInfo
    data object Failed : MediaInfo
    data class File(val candidate: Candidate) : MediaInfo
    data class Stream(val variants: List<StreamVariant>, val durationSeconds: Double, val fragmented: Boolean) : MediaInfo
    data object StreamFailed : MediaInfo
    data object StreamUnsupported : MediaInfo
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val deeper = app.deeperApp
    val protection = deeper.protection
    private val analyzer = LinkAnalyzer(deeper.httpClient)

    private val _downloadLinks = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Links the page itself asked to download (a tapped download link). */
    val downloadLinks: SharedFlow<String> = _downloadLinks.asSharedFlow()

    val controller = BrowserController(app, protection) { _downloadLinks.tryEmit(it) }

    private val _info = MutableStateFlow<Map<String, MediaInfo>>(emptyMap())
    val info: StateFlow<Map<String, MediaInfo>> = _info.asStateFlow()
    private val started = HashSet<String>()

    private fun headers(): Map<String, String> = controller.url.takeIf { it.startsWith("http") }?.let { mapOf("Referer" to it) } ?: emptyMap()

    /** Starts looking at an item (size, name, qualities) once. */
    fun ensureInfo(media: DetectedMedia) {
        if (!started.add(media.url)) return
        _info.update { it + (media.url to MediaInfo.Loading) }
        viewModelScope.launch {
            val result = try {
                if (media.kind == MediaKind.STREAM) resolveStream(media) else resolveFile(media)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (media.kind == MediaKind.STREAM) MediaInfo.StreamFailed else MediaInfo.Failed
            }
            _info.update { it + (media.url to result) }
        }
    }

    /** Lets the user try again after a failure. */
    fun retry(media: DetectedMedia) {
        started.remove(media.url)
        ensureInfo(media)
    }

    private suspend fun resolveFile(media: DetectedMedia): MediaInfo =
        MediaInfo.File(analyzer.analyze(media.url, headers()).candidates.first())

    private suspend fun fetchText(url: String): String = withContext(Io.dispatcher) {
        val request = Request.Builder().url(url).apply { headers().forEach { (k, v) -> header(k, v) } }.build()
        deeper.httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            resp.peekBody(2L * 1024 * 1024).string()
        }
    }

    private suspend fun resolveStream(media: DetectedMedia): MediaInfo {
        val parsed = HlsPlaylist.parse(fetchText(media.url), media.url) ?: return MediaInfo.StreamFailed
        return when (parsed) {
            is HlsPlaylist.Media -> {
                if (!parsed.supported) MediaInfo.StreamUnsupported
                else MediaInfo.Stream(
                    listOf(StreamVariant(media.url, "", -1, false)),
                    parsed.durationSeconds,
                    parsed.initSegmentUrl != null,
                )
            }
            is HlsPlaylist.Master -> {
                if (parsed.variants.isEmpty()) return MediaInfo.StreamFailed
                controller.hideMedia(parsed.variants.map { it.url })
                // All levels have the same length, so one of them tells us the duration.
                val sample = parsed.variants.firstOrNull { !it.separateAudio } ?: parsed.variants.first()
                val inner = runCatching { HlsPlaylist.parse(fetchText(sample.url), sample.url) as? HlsPlaylist.Media }.getOrNull()
                if (inner != null && !inner.supported) return MediaInfo.StreamUnsupported
                val duration = inner?.durationSeconds ?: 0.0
                MediaInfo.Stream(
                    parsed.variants.map { StreamVariant(it.url, it.label, it.estimatedBytes(duration), it.separateAudio) },
                    duration,
                    inner?.initSegmentUrl != null,
                )
            }
        }
    }

    /** Adds a detected file, or one quality of a stream, to the downloads. Returns true when it was added. */
    fun download(media: DetectedMedia, variant: StreamVariant? = null): Boolean {
        val page = controller.url.takeIf { it.startsWith("http") }
        return when (val info = _info.value[media.url]) {
            is MediaInfo.File -> {
                deeper.engine.add(listOf(info.candidate.copy(referer = page)))
                true
            }
            is MediaInfo.Stream -> {
                val chosen = variant ?: info.variants.firstOrNull() ?: return false
                val base = FileNames.sanitize(controller.title.ifBlank { media.label }.ifBlank { "video" }).substringBeforeLast('.')
                val quality = chosen.label.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
                val ext = if (info.fragmented) "mp4" else "ts"
                deeper.engine.add(
                    listOf(
                        Candidate(
                            url = chosen.url,
                            fileName = "$base$quality.$ext",
                            mimeType = if (info.fragmented) "video/mp4" else "video/mp2t",
                            sizeBytes = chosen.estimatedBytes,
                            announcesRanges = false,
                            validator = null,
                            isStream = true,
                            referer = page,
                        ),
                    ),
                )
                true
            }
            else -> false
        }
    }

    override fun onCleared() {
        controller.destroy()
        super.onCleared()
    }
}
