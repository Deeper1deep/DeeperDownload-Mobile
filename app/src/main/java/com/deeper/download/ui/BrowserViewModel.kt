package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.BrowserStore
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.browser.MediaKind
import com.deeper.download.core.Bookmark
import com.deeper.download.core.FailReason
import com.deeper.download.core.FileNames
import com.deeper.download.core.HttpFailure
import com.deeper.download.core.RequestHeaders
import com.deeper.download.core.qualityLabel
import com.deeper.download.core.titleFileName
import com.deeper.download.core.HistoryEntry
import com.deeper.download.core.addVisit
import com.deeper.download.core.removeBookmark
import com.deeper.download.core.isBookmarked as isBookmarkedInList
import com.deeper.download.core.toggleBookmark as toggleBookmarkInList
import com.deeper.download.deeperApp
import com.deeper.download.engine.AnalysisException
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.HlsPlaylist
import com.deeper.download.engine.Io
import com.deeper.download.engine.LinkAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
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
import java.io.File

/** One quality level of a stream, ready to show. [estimatedBytes] is -1 when unknown. */
data class StreamVariant(
    val url: String,
    val label: String,
    val estimatedBytes: Long,
    val separateAudio: Boolean,
    /** Picture height and announced bitrate, kept so the sheet can label the quality with the shared rules in core. */
    val height: Int = 0,
    val bandwidth: Long = 0,
)

/** What the app has learned about one detected item. */
sealed interface MediaInfo {
    data object Loading : MediaInfo
    data class Failed(val reason: FailReason? = null) : MediaInfo
    data class File(val candidate: Candidate) : MediaInfo
    data class Stream(val variants: List<StreamVariant>, val durationSeconds: Double, val fragmented: Boolean) : MediaInfo
    data class StreamFailed(val reason: FailReason? = null) : MediaInfo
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

    // ---- History and bookmarks (stored locally, see BrowserStore) ----

    private val browserStore = BrowserStore(File(app.filesDir, "browser_data.json"))

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    /** Save requests for the store; conflated, so a burst of changes becomes one save of the newest state. */
    private val browserSaveSignal = Channel<Unit>(Channel.CONFLATED)

    init {
        deeper.webUserAgent = controller.userAgent
        val (storedHistory, storedBookmarks) = browserStore.load()
        _history.value = storedHistory
        _bookmarks.value = storedBookmarks
        controller.onVisit = { url, isReload ->
            if (!isReload && url.startsWith("http")) recordVisit(url)
        }
        controller.onTitleChanged = { refreshTopHistoryTitle() }
        // The one writer for the browser store: saves run one at a time, in
        // order, and always write the latest state (the same pattern the
        // download engine uses for its own store).
        viewModelScope.launch {
            for (signal in browserSaveSignal) {
                withContext(Io.dispatcher) { browserStore.save(_history.value, _bookmarks.value) }
            }
        }
    }

    private fun recordVisit(url: String) {
        // A visit to the page already at the top (a redirect hop, an anchor) is
        // not a new entry; the title refresh below keeps its name current.
        if (_history.value.firstOrNull()?.url == url) return
        val entry = HistoryEntry(url, controller.title.ifBlank { url }, System.currentTimeMillis())
        _history.value = addVisit(_history.value, entry, MAX_HISTORY)
        persistBrowserData()
    }

    private fun refreshTopHistoryTitle() {
        val top = _history.value.firstOrNull() ?: return
        val title = controller.title
        if (top.url != controller.url || title.isBlank() || top.title == title) return
        _history.value = listOf(top.copy(title = title)) + _history.value.drop(1)
        persistBrowserData()
    }

    private fun persistBrowserData() {
        // Only signals the writer coroutine (see init); it reads the current
        // state when it runs, so saves can never overlap or go out of order.
        browserSaveSignal.trySend(Unit)
    }

    fun clearHistory() {
        _history.value = emptyList()
        persistBrowserData()
    }

    fun isBookmarked(url: String): Boolean = isBookmarkedInList(_bookmarks.value, url)

    /** The star button: bookmarks the current page, or removes its bookmark. */
    fun toggleBookmark() {
        val url = controller.url
        if (!url.startsWith("http")) return
        val bookmark = Bookmark(url, controller.title.ifBlank { url }, System.currentTimeMillis())
        _bookmarks.value = toggleBookmarkInList(_bookmarks.value, bookmark)
        persistBrowserData()
    }

    fun removeBookmark(url: String) {
        _bookmarks.value = removeBookmark(_bookmarks.value, url)
        persistBrowserData()
    }

    /** Opens a history or bookmark entry in the browser. */
    fun openEntry(url: String) {
        controller.load(url)
    }

    private val _info = MutableStateFlow<Map<String, MediaInfo>>(emptyMap())
    val info: StateFlow<Map<String, MediaInfo>> = _info.asStateFlow()
    private val started = HashSet<String>()

    /** Referer, Origin and the WebView's User-Agent for requests about this page's media. Cookies are added per address by the HTTP client. */
    private fun headers(): Map<String, String> =
        RequestHeaders.build(controller.url.takeIf { it.startsWith("http") }, controller.userAgent)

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
                val reason = reasonOf(e)
                if (media.kind == MediaKind.STREAM) MediaInfo.StreamFailed(reason) else MediaInfo.Failed(reason)
            }
            _info.update { it + (media.url to result) }
        }
    }

    /** Lets the user try again after a failure. */
    fun retry(media: DetectedMedia) {
        started.remove(media.url)
        ensureInfo(media)
    }

    private fun reasonOf(e: Exception): FailReason = when (e) {
        is AnalysisException -> when (e.kind) {
            AnalysisException.Kind.HTTP -> FailReason(FailReason.Kind.HTTP, e.httpCode)
            AnalysisException.Kind.NETWORK -> FailReason(FailReason.Kind.NETWORK)
            else -> FailReason(FailReason.Kind.OTHER)
        }
        else -> FailReason.of(e)
    }

    private suspend fun resolveFile(media: DetectedMedia): MediaInfo =
        MediaInfo.File(analyzer.analyze(media.url, headers()).candidates.first())

    private suspend fun fetchText(url: String): String = withContext(Io.dispatcher) {
        val request = Request.Builder().url(url).apply { headers().forEach { (k, v) -> header(k, v) } }.build()
        deeper.httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpFailure(resp.code)
            resp.peekBody(2L * 1024 * 1024).string()
        }
    }

    private suspend fun resolveStream(media: DetectedMedia): MediaInfo {
        val parsed = HlsPlaylist.parse(fetchText(media.url), media.url) ?: return MediaInfo.StreamFailed(FailReason.NOT_PLAYLIST)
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
                if (parsed.variants.isEmpty()) return MediaInfo.StreamFailed(FailReason.NOT_PLAYLIST)
                controller.hideMedia(parsed.variants.map { it.url } + parsed.audioUrls)
                // All levels have the same length, so one of them tells us the duration.
                val sample = parsed.variants.firstOrNull { !it.separateAudio } ?: parsed.variants.first()
                val inner = runCatching { HlsPlaylist.parse(fetchText(sample.url), sample.url) as? HlsPlaylist.Media }.getOrNull()
                if (inner != null && !inner.supported) return MediaInfo.StreamUnsupported
                val duration = inner?.durationSeconds ?: 0.0
                MediaInfo.Stream(
                    parsed.variants.map {
                        StreamVariant(it.url, qualityLabel(it.height, it.bandwidth), it.estimatedBytes(duration), it.separateAudio, it.height, it.bandwidth)
                    },
                    duration,
                    inner?.initSegmentUrl != null,
                )
            }
        }
    }

    /** Adds a detected file, or one quality of a stream, to the downloads. Returns true when it was added. */
    fun download(media: DetectedMedia, variant: StreamVariant? = null): Boolean {
        val page = controller.url.takeIf { it.startsWith("http") }
        val takenNames = deeper.engine.items.value.map { it.fileName }.toSet()
        return when (val info = _info.value[media.url]) {
            is MediaInfo.File -> {
                // The page's video is saved under the page title, cleaned — not
                // whatever name the CDN gave the file. Other files keep the
                // name the analyzer resolved for them.
                val candidate = if (media.kind == MediaKind.VIDEO) {
                    val ext = info.candidate.fileName.substringAfterLast('.', "")
                    info.candidate.copy(
                        fileName = titleFileName(controller.title, media.label, ext, existingNames = takenNames),
                        referer = page,
                    )
                } else {
                    info.candidate.copy(referer = page)
                }
                deeper.engine.add(listOf(candidate))
                true
            }
            is MediaInfo.Stream -> {
                val chosen = variant ?: info.variants.firstOrNull() ?: return false
                val quality = chosen.label.ifBlank { qualityLabel(chosen.height, chosen.bandwidth) }
                val ext = if (info.fragmented) "mp4" else "ts"
                deeper.engine.add(
                    listOf(
                        Candidate(
                            url = chosen.url,
                            fileName = titleFileName(
                                controller.title,
                                media.label,
                                ext,
                                qualifier = quality.ifBlank { null },
                                existingNames = takenNames,
                            ),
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

    private companion object {
        /** The history cap from the browser spec in docs/SPEC_browser_tabs_history.md. */
        const val MAX_HISTORY = 2000
    }
}
