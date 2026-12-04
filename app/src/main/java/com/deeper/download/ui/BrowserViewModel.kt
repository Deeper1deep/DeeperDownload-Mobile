package com.deeper.download.ui

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.BrowserStore
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.browser.MediaKind
import com.deeper.download.core.BrowserTabState
import com.deeper.download.core.Bookmark
import com.deeper.download.core.FailReason
import com.deeper.download.core.FileNames
import com.deeper.download.core.HttpFailure
import com.deeper.download.core.RequestContext
import com.deeper.download.core.SheetRoute
import com.deeper.download.core.SheetRouting
import com.deeper.download.core.YouTubeFormats
import com.deeper.download.core.YoutubeUrls
import com.deeper.download.core.activeTabIndex
import com.deeper.download.core.findFresherUrl
import com.deeper.download.core.clampTextZoom
import com.deeper.download.core.closeBrowserTab
import com.deeper.download.core.openBrowserTab
import com.deeper.download.core.qualityLabel
import com.deeper.download.core.restoredTabs
import com.deeper.download.core.snapshotsOf
import com.deeper.download.core.titleFileName
import com.deeper.download.core.HistoryEntry
import com.deeper.download.core.addVisit
import com.deeper.download.core.BookmarkLibrary
import com.deeper.download.core.BookmarkMergeStats
import com.deeper.download.core.ClearRange
import com.deeper.download.core.FolderBookmark
import com.deeper.download.core.clearRangeCutoff
import com.deeper.download.core.keepEntriesBefore
import com.deeper.download.core.mergeNetscapeImport
import com.deeper.download.core.parseNetscapeBookmarks
import com.deeper.download.core.toFlatBookmarks
import com.deeper.download.core.writeNetscapeBookmarks
import com.deeper.download.core.addBookmark
import com.deeper.download.core.containsUrl
import com.deeper.download.core.createFolder
import com.deeper.download.core.deleteFolder
import com.deeper.download.core.editBookmark
import com.deeper.download.core.moveBookmark
import com.deeper.download.core.moveFolder
import com.deeper.download.core.removeBookmark
import com.deeper.download.core.removeBookmarkEverywhere
import com.deeper.download.core.renameFolder
import com.deeper.download.deeperApp
import com.deeper.download.engine.AnalysisException
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.HlsPlaylist
import com.deeper.download.engine.Io
import com.deeper.download.engine.LinkAnalyzer
import com.deeper.download.engine.NewPipeYouTubeSource
import com.deeper.download.engine.YouTubeUnavailableException
import com.deeper.download.platform.BrowserMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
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
    /** True when the address is a plain file (a YouTube stream), not an HLS playlist: it downloads as one file, not joined segments. */
    val isDirectFile: Boolean = false,
    /** The file's content type, for direct files only. */
    val mimeType: String? = null,
)

/** What the app has learned about one detected item. */
sealed interface MediaInfo {
    data object Loading : MediaInfo
    data class Failed(val reason: FailReason? = null) : MediaInfo
    data class File(val candidate: Candidate) : MediaInfo
    data class Stream(
        val variants: List<StreamVariant>,
        val durationSeconds: Double,
        val fragmented: Boolean,
        /** True when every variant is a direct file (YouTube): the sheet hides its "saved as joined TS" note. */
        val directFiles: Boolean = false,
    ) : MediaInfo
    data class StreamFailed(val reason: FailReason? = null) : MediaInfo
    data object StreamUnsupported : MediaInfo
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val deeper = app.deeperApp
    val protection = deeper.protection
    private val analyzer = LinkAnalyzer(
        deeper.httpClient,
        NewPipeYouTubeSource(deeper.httpClient, deeper.requestContextProvider),
    )
    private val youTube = NewPipeYouTubeSource(deeper.httpClient, deeper.requestContextProvider)

    private val _downloadLinks = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Links the page itself asked to download (a tapped download link). */
    val downloadLinks: SharedFlow<String> = _downloadLinks.asSharedFlow()

    // ---- Tabs ----
    // Each tab owns a BrowserController (and its WebView); controllers are
    // created lazily, when their tab is first shown. The pure tab rules
    // (limit, closing, persistence snapshots) live in core/BrowserTabs.kt.

    private val browserStore = BrowserStore(File(app.filesDir, "browser_data.json"))

    private val _tabs = MutableStateFlow<List<BrowserTabState>>(emptyList())
    val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow("")
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val controllers = HashMap<String, BrowserController>()
    private var tabSerial = 0

    private fun newTabId(): String = "tab-${System.currentTimeMillis()}-${tabSerial++}"

    /** The active tab's controller, created on first use. Everything that used to talk to the one controller talks to this. */
    val controller: BrowserController
        get() = controllers.getOrPut(_activeTabId.value) { createController(_activeTabId.value) }

    /** The active tab's state record, for the screen (incognito marker, desktop flag, zoom). */
    fun activeTab(): BrowserTabState? = _tabs.value.firstOrNull { it.id == _activeTabId.value }

    private fun createController(tabId: String): BrowserController {
        val tab = _tabs.value.firstOrNull { it.id == tabId }
        val created = BrowserController(getApplication(), protection) { _downloadLinks.tryEmit(it) }
        if (tab?.incognito == true) created.applyIncognitoSettings()
        if (tab != null) {
            created.applyDesktopMode(tab.desktop)
            created.setTextZoom(tab.textZoom)
        }
        val privacy = deeper.settings.settings.value
        created.applyPrivacySettings(privacy.blockThirdPartyCookies, privacy.doNotTrack)
        created.onVisit = { url, isReload ->
            updateTab(tabId) { it.copy(url = url) }
            // Incognito tabs never reach the history list.
            if (!isReload && url.startsWith("http") && tab?.incognito != true) {
                recordVisit(url, created.title)
            }
            // In-page (SPA) navigations reach here without a page start,
            // e.g. moving between YouTube videos: the context must follow.
            if (tabId == _activeTabId.value) refreshRequestContext()
        }
        created.onPageStarted = {
            if (tabId == _activeTabId.value) refreshRequestContext()
        }
        created.onTitleChanged = {
            updateTab(tabId) { it.copy(title = created.title) }
            if (tabId == _activeTabId.value) refreshTopHistoryTitle(created)
        }
        return created
    }

    private fun updateTab(tabId: String, change: (BrowserTabState) -> BrowserTabState) {
        val current = _tabs.value
        val index = current.indexOfFirst { it.id == tabId }
        if (index < 0) return
        val updated = change(current[index])
        if (updated == current[index]) return
        _tabs.value = current.toMutableList().also { it[index] = updated }
        persistBrowserData()
    }

    private fun defaultDesktop(): Boolean =
        deeper.settings.settings.value.browserMode == BrowserMode.DESKTOP

    /** Opens a tab and switches to it. Returns false when the tab limit is reached. */
    fun newTab(incognito: Boolean = false): Boolean {
        val tab = BrowserTabState(
            id = newTabId(),
            incognito = incognito,
            desktop = defaultDesktop(),
        )
        val updated = openBrowserTab(_tabs.value, tab) ?: return false
        _tabs.value = updated
        _activeTabId.value = tab.id
        persistBrowserData()
        refreshRequestContext()
        return true
    }

    fun switchTab(tabId: String) {
        if (_tabs.value.none { it.id == tabId }) return
        _activeTabId.value = tabId
        persistBrowserData()
        refreshRequestContext()
    }

    fun closeTab(tabId: String) {
        val closing = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val (updated, newActive) = closeBrowserTab(_tabs.value, _activeTabId.value, tabId, newTabId())
        controllers.remove(tabId)?.let { closingController ->
            if (closing.incognito) closingController.clearIncognitoTraces()
            closingController.destroy()
        }
        _tabs.value = updated
        _activeTabId.value = newActive
        // The last incognito tab is gone: drop the session cookies it shared
        // the app-wide store with (that store is the WebView platform's, and
        // session cookies are the part an incognito session owns).
        if (closing.incognito && updated.none { it.incognito }) {
            CookieManager.getInstance().removeSessionCookies(null)
        }
        persistBrowserData()
        refreshRequestContext()
    }

    /** Desktop mode for the active tab: applies the user agent and reloads the page with it. */
    fun toggleDesktopMode() {
        val tab = activeTab() ?: return
        val desktop = !tab.desktop
        updateTab(tab.id) { it.copy(desktop = desktop) }
        controller.applyDesktopMode(desktop)
        refreshRequestContext()
        if (controller.url.isNotEmpty()) controller.reload()
    }

    /** Text zoom for the active tab (kept per tab), clamped to the offered range. */
    fun setTextZoom(percent: Int) {
        val tab = activeTab() ?: return
        val zoom = clampTextZoom(percent)
        if (zoom == tab.textZoom) return
        updateTab(tab.id) { it.copy(textZoom = zoom) }
        controller.setTextZoom(zoom)
    }

    // ---- History and bookmarks (stored locally, see BrowserStore) ----

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    /** The foldered bookmark library; [_bookmarks] is its flat view for the quick sheet and the star. */
    private val _bookmarkLibrary = MutableStateFlow(BookmarkLibrary())
    val bookmarkLibrary: StateFlow<BookmarkLibrary> = _bookmarkLibrary.asStateFlow()

    /** Save requests for the store; conflated, so a burst of changes becomes one save of the newest state. */
    private val browserSaveSignal = Channel<Unit>(Channel.CONFLATED)

    init {
        val (storedHistory, _) = browserStore.load()
        _history.value = storedHistory
        _bookmarkLibrary.value = browserStore.loadLibrary()
        _bookmarks.value = _bookmarkLibrary.value.toFlatBookmarks()
        // Restore the saved session: normal tabs only (incognito tabs are
        // never saved), in their saved order, with the saved active tab.
        val (snapshots, savedActive) = browserStore.loadTabs()
        val restored = restoredTabs(snapshots) { newTabId() }
        _tabs.value = restored.ifEmpty { listOf(BrowserTabState(id = newTabId(), desktop = defaultDesktop())) }
        _activeTabId.value = _tabs.value[savedActive.coerceIn(0, _tabs.value.lastIndex)].id
        refreshRequestContext()
        // The one writer for the browser store: saves run one at a time, in
        // order, and always write the latest state (the same pattern the
        // download engine uses for its own store).
        viewModelScope.launch {
            for (signal in browserSaveSignal) {
                withContext(Io.dispatcher) {
                    browserStore.save(
                        _history.value,
                        _bookmarks.value,
                        snapshotsOf(_tabs.value),
                        activeTabIndex(_tabs.value, _activeTabId.value),
                        library = _bookmarkLibrary.value,
                    )
                }
            }
        }
        // Privacy settings reach every open tab's WebView as they change
        // (new tabs get them in createController).
        viewModelScope.launch {
            deeper.settings.settings.collect { s ->
                controllers.values.forEach { it.applyPrivacySettings(s.blockThirdPartyCookies, s.doNotTrack) }
            }
        }
    }

    private fun recordVisit(url: String, title: String) {
        // A visit to the page already at the top (a redirect hop, an anchor) is
        // not a new entry; the title refresh below keeps its name current.
        if (_history.value.firstOrNull()?.url == url) return
        val entry = HistoryEntry(url, title.ifBlank { url }, System.currentTimeMillis())
        _history.value = addVisit(_history.value, entry, MAX_HISTORY)
        persistBrowserData()
    }

    private fun refreshTopHistoryTitle(source: BrowserController) {
        val top = _history.value.firstOrNull() ?: return
        val title = source.title
        if (top.url != source.url || title.isBlank() || top.title == title) return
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

    /** Clears history entries in [range] (the manager's range dialog); older entries are kept. */
    fun clearHistoryRange(range: ClearRange) {
        val now = System.currentTimeMillis()
        val offsetMinutes = java.util.TimeZone.getDefault().getOffset(now) / 60_000
        _history.value = keepEntriesBefore(_history.value, clearRangeCutoff(range, now, offsetMinutes))
        persistBrowserData()
    }

    /** Deletes the given history entries (the manager's multi-select). */
    fun deleteHistoryEntries(urls: Set<String>) {
        _history.value = _history.value.filterNot { it.url in urls }
        persistBrowserData()
    }

    /** Keeps the flat bookmark view and the store in step with the library. */
    private fun updateLibrary(next: BookmarkLibrary) {
        _bookmarkLibrary.value = next
        _bookmarks.value = next.toFlatBookmarks()
        persistBrowserData()
    }

    fun isBookmarked(url: String): Boolean = _bookmarkLibrary.value.containsUrl(url)

    /** The star button: bookmarks the current page at the root, or removes its bookmark from wherever it is. */
    fun toggleBookmark() {
        val url = controller.url
        if (!url.startsWith("http")) return
        val library = _bookmarkLibrary.value
        if (library.containsUrl(url)) {
            updateLibrary(library.removeBookmarkEverywhere(url))
        } else {
            val bookmark = FolderBookmark(url, controller.title.ifBlank { url }, System.currentTimeMillis())
            library.addBookmark(bookmark)?.let { updateLibrary(it) }
        }
    }

    fun removeBookmark(url: String) {
        updateLibrary(_bookmarkLibrary.value.removeBookmarkEverywhere(url))
    }

    // ---- Bookmark folders (the manager) ----

    /** Creates a folder and returns its id, or null when the pure rules refuse it. */
    fun createBookmarkFolder(name: String, parentId: String?): String? {
        val id = java.util.UUID.randomUUID().toString()
        val next = _bookmarkLibrary.value.createFolder(id, name, parentId) ?: return null
        updateLibrary(next)
        return id
    }

    fun renameBookmarkFolder(id: String, name: String) {
        updateLibrary(_bookmarkLibrary.value.renameFolder(id, name))
    }

    fun deleteBookmarkFolder(id: String, moveContentsToRoot: Boolean) {
        updateLibrary(_bookmarkLibrary.value.deleteFolder(id, moveContentsToRoot))
    }

    fun moveBookmarkFolder(id: String, newParentId: String?) {
        _bookmarkLibrary.value.moveFolder(id, newParentId)?.let { updateLibrary(it) }
    }

    fun addBookmarkTo(url: String, title: String, folderId: String?) {
        val bookmark = FolderBookmark(url, title.ifBlank { url }, System.currentTimeMillis(), folderId)
        _bookmarkLibrary.value.addBookmark(bookmark)?.let { updateLibrary(it) }
    }

    fun editBookmark(folderId: String?, url: String, newTitle: String, newUrl: String) {
        _bookmarkLibrary.value.editBookmark(folderId, url, newTitle, newUrl)?.let { updateLibrary(it) }
    }

    fun moveBookmarkTo(url: String, fromFolderId: String?, toFolderId: String?) {
        _bookmarkLibrary.value.moveBookmark(url, fromFolderId, toFolderId)?.let { updateLibrary(it) }
    }

    fun removeFolderBookmark(url: String, folderId: String?) {
        updateLibrary(_bookmarkLibrary.value.removeBookmark(url, folderId))
    }

    /** The whole library as a Netscape bookmark file (the export picker's content). */
    fun exportBookmarksText(): String = writeNetscapeBookmarks(_bookmarkLibrary.value)

    /** Imports a Netscape bookmark file's text, merging without duplicates; returns what happened. */
    fun importBookmarksText(text: String): BookmarkMergeStats {
        val parsed = parseNetscapeBookmarks(text)
        val (next, stats) = mergeNetscapeImport(_bookmarkLibrary.value, parsed) { java.util.UUID.randomUUID().toString() }
        updateLibrary(next)
        return stats
    }

    /** Opens a history or bookmark entry in the browser. */
    fun openEntry(url: String) {
        controller.load(url)
    }

    private val _info = MutableStateFlow<Map<String, MediaInfo>>(emptyMap())
    val info: StateFlow<Map<String, MediaInfo>> = _info.asStateFlow()
    private val started = HashSet<String>()

    /**
     * The request context for the active tab's page: its URL, the WebView's
     * live User-Agent, and whether the tab is incognito. Cookies are added
     * per address by the HTTP client, never here. Main thread only (see
     * [refreshRequestContext]): callers run on the main dispatcher and
     * capture the snapshot before switching to I/O threads.
     */
    private fun context(): RequestContext = RequestContext(
        pageUrl = controller.url.takeIf { it.startsWith("http") },
        userAgent = controller.userAgent,
        incognito = activeTab()?.incognito ?: false,
    )

    /**
     * Publishes the active tab's context for OkHttp threads (the interceptor
     * reads the snapshot) and mirrors the UA in [DeeperApp.webUserAgent].
     * Main thread only: [BrowserController.userAgent] reads WebView
     * settings, which may only be read on the main thread.
     */
    fun refreshRequestContext() {
        val snapshot = context()
        deeper.requestContextProvider.current = snapshot
        deeper.webUserAgent = snapshot.userAgent
    }

    /** Starts looking at an item (size, name, qualities) once. */
    fun ensureInfo(media: DetectedMedia) {
        if (!started.add(media.url)) return
        _info.update { it + (media.url to MediaInfo.Loading) }
        viewModelScope.launch {
            val result = resolveSafely(media)
            _info.update { it + (media.url to result) }
        }
    }

    private suspend fun resolveSafely(media: DetectedMedia): MediaInfo = try {
        when (SheetRouting.route(controller.url.takeIf { it.startsWith("http") }, media.url, media.kind == MediaKind.STREAM)) {
            SheetRoute.YOUTUBE_ENTRY -> resolveYouTube(media)
            // A captured playback address on a YouTube page: resolve the
            // page itself through the extractor, never probe the address.
            SheetRoute.YOUTUBE_PAGE -> resolveYouTube(media.copy(url = controller.url))
            SheetRoute.STREAM -> resolveStream(media)
            SheetRoute.FILE -> resolveFile(media)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val reason = reasonOf(e)
        // A transient network failure must not stick: clearing the
        // once-per-URL guard lets reopening the sheet retry. Terminal
        // failures (unavailable, unsupported, HTTP) stay cached until
        // Refresh, as before.
        if (reason.kind == FailReason.Kind.NETWORK) started.remove(media.url)
        if (media.kind == MediaKind.STREAM) MediaInfo.StreamFailed(reason) else MediaInfo.Failed(reason)
    }

    /**
     * Lets the user try again after a failure. Captured addresses can carry short-lived signed tokens, so the
     * page is scanned again first; if it now offers a newly signed address for the same media, that one is
     * looked at instead of the stale one. The answer is kept under the row's own address, so the row updates
     * (and downloads from it use the fresh addresses).
     */
    fun retry(media: DetectedMedia) {
        started.add(media.url)
        _info.update { it + (media.url to MediaInfo.Loading) }
        viewModelScope.launch {
            controller.scanNow()
            delay(RESCAN_WAIT_MS)
            val fresher = findFresherUrl(media.url, controller.media.filter { it.kind == media.kind }.map { it.url })
            val result = resolveSafely(if (fresher != null) media.copy(url = fresher) else media)
            _info.update { it + (media.url to result) }
        }
    }

    private fun reasonOf(e: Exception): FailReason = when (e) {
        // An unavailable YouTube video (age-restricted, private, sign-in)
        // is not a generic probe failure: it gets its own kind so the
        // sheet can show the same "unavailable" meaning as Add-Link
        // instead of the misleading "couldn't reach the file" text.
        is YouTubeUnavailableException -> FailReason(FailReason.Kind.UNAVAILABLE)
        is AnalysisException -> when (e.kind) {
            AnalysisException.Kind.HTTP -> FailReason(FailReason.Kind.HTTP, e.httpCode)
            AnalysisException.Kind.NETWORK -> FailReason(FailReason.Kind.NETWORK)
            else -> FailReason(FailReason.Kind.OTHER)
        }
        else -> FailReason.of(e)
    }

    /** Re-probes every item in [items] (the media sheet's Refresh). */
    fun refreshInfo(items: List<DetectedMedia>) {
        items.forEach { started.remove(it.url) }
        items.forEach { ensureInfo(it) }
    }

    private suspend fun resolveFile(media: DetectedMedia): MediaInfo {
        val snapshot = context()
        val headers = snapshot.toHeaders()
        return MediaInfo.File(analyzer.analyze(media.url, headers).candidates.first())
    }

    /**
     * A YouTube video page: the extractor turns the page address into
     * stream choices, reusing the same format picker as the add-link
     * flow. Combined and sound-only streams download as plain files;
     * picture-only streams are listed disabled (the sheet's existing
     * separate-audio note) because the app has no merge yet. A live
     * broadcast is unsupported, and an HLS playlist is offered only
     * when no plain-file choice exists. Failures (age-restricted,
     * private, sign-in) reach [resolveSafely] as exceptions and show
     * as a failed row, like any other probe failure.
     */
    private suspend fun resolveYouTube(media: DetectedMedia): MediaInfo {
        // The extractor is always given the canonical watch address,
        // whatever form the entry arrived in (a WebView URL carrying
        // playlist/index parameters, an embed, a Shorts address).
        val canonicalUrl = YoutubeUrls.videoId(media.url)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: media.url
        val video = withContext(Io.dispatcher) { youTube.fetch(canonicalUrl) }
        if (video.isLive) return MediaInfo.StreamUnsupported
        val options = YouTubeFormats.options(video)
        val variants = options.map { option ->
            StreamVariant(
                url = option.url,
                label = option.label,
                estimatedBytes = option.estimatedBytes,
                separateAudio = option.isVideoOnly,
                height = option.height,
                bandwidth = option.bitrate.toLong(),
                isDirectFile = true,
                mimeType = option.mimeType,
            )
        }.toMutableList()
        if (variants.none { !it.separateAudio } && !video.hlsUrl.isNullOrBlank()) {
            variants += StreamVariant(video.hlsUrl, "", -1, false)
        }
        if (variants.isEmpty()) return MediaInfo.Failed(FailReason(FailReason.Kind.OTHER))
        return MediaInfo.Stream(
            variants = variants,
            durationSeconds = (video.durationSeconds.takeIf { it > 0 } ?: 0).toDouble(),
            fragmented = false,
            directFiles = variants.all { it.isDirectFile },
        )
    }

    private suspend fun fetchText(url: String): String {
        // Captured on the main dispatcher, before switching to I/O: the
        // context carries the page URL and live UA as a tag, and the
        // interceptor derives the headers per hop. No frozen header map.
        val snapshot = context()
        return withContext(Io.dispatcher) {
            val request = Request.Builder().url(url)
                .tag(RequestContext::class.java, snapshot)
                .build()
            deeper.httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw HttpFailure(resp.code)
                resp.peekBody(2L * 1024 * 1024).string()
            }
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
                if (chosen.separateAudio) return false
                if (chosen.isDirectFile) {
                    // A YouTube stream: one plain file, saved under the page
                    // title and its quality, with the page as Referer (the
                    // engine adds the browser's cookies per address).
                    val ext = FileNames.extensionForMime(chosen.mimeType)
                        ?: if (chosen.mimeType?.contains("opus", ignoreCase = true) == true) "opus" else "mp4"
                    val quality = chosen.label.ifBlank { qualityLabel(chosen.height, chosen.bandwidth) }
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
                                mimeType = chosen.mimeType,
                                sizeBytes = chosen.estimatedBytes,
                                announcesRanges = false,
                                validator = null,
                                isStream = false,
                                referer = page,
                            ),
                        ),
                    )
                    return true
                }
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
        controllers.values.forEach { it.destroy() }
        controllers.clear()
        super.onCleared()
    }

    private companion object {
        /** The history cap from the browser spec in docs/SPEC_browser_tabs_history.md. */
        const val MAX_HISTORY = 2000

        /** Time given to the page scan (it answers asynchronously) before a retry looks for a fresher address. */
        const val RESCAN_WAIT_MS = 1200L
    }
}
