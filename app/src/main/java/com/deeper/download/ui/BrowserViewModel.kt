package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.browser.BrowserController
import com.deeper.download.browser.BrowserStore
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.browser.MediaKind
import com.deeper.download.core.BrowserTabState
import com.deeper.download.core.Bookmark
import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.FailReason
import com.deeper.download.core.FileCategory
import com.deeper.download.core.FileNames
import com.deeper.download.core.HttpFailure
import com.deeper.download.core.streamQualityLabel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.deeper.download.core.RequestContext
import com.deeper.download.core.SheetRoute
import com.deeper.download.core.DashProblem
import com.deeper.download.core.SheetRouting
import com.deeper.download.core.dashChoices
import com.deeper.download.core.dashProblem
import com.deeper.download.core.dashVariantUrl
import com.deeper.download.core.isDashKey
import com.deeper.download.core.parseDashManifest
import com.deeper.download.core.YouTubeFormats
import com.deeper.download.core.YouTubePresentation
import com.deeper.download.core.YouTubeQualityList
import com.deeper.download.core.YoutubeUrls
import com.deeper.download.core.pairVideoWithAudio
import kotlinx.coroutines.sync.withLock
import com.deeper.download.core.activeTabIndex
import com.deeper.download.core.cleanYouTubePageTitle
import com.deeper.download.core.findFresherUrl
import com.deeper.download.core.clampTextZoom
import com.deeper.download.core.closeBrowserTab
import com.deeper.download.core.closeBrowserTabsToRight
import com.deeper.download.core.closeOtherBrowserTabs
import com.deeper.download.core.moveBrowserTab
import com.deeper.download.core.openBrowserTab
import com.deeper.download.core.pinBrowserTab
import com.deeper.download.core.popClosedTab
import com.deeper.download.core.pushClosedTab
import com.deeper.download.core.touchBrowserTab
import com.deeper.download.core.webViewsToRelease
import com.deeper.download.core.qualityLabel
import com.deeper.download.core.prepareEditedName
import com.deeper.download.core.resolvedDownloadName
import com.deeper.download.core.urlFileName
import com.deeper.download.core.restoredTabs
import com.deeper.download.core.snapshotsOf
import com.deeper.download.core.HistoryEntry
import com.deeper.download.core.RequestHeaders
import com.deeper.download.core.addVisit
import com.deeper.download.core.addShortcut
import com.deeper.download.core.editShortcut
import com.deeper.download.core.removeShortcut
import com.deeper.download.core.addToReadingList
import com.deeper.download.core.setRead
import com.deeper.download.core.removeFromReadingList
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
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.HlsPlaylist
import com.deeper.download.engine.Io
import com.deeper.download.engine.LinkAnalyzer
import com.deeper.download.engine.NewPipeYouTubeSource
import com.deeper.download.engine.YouTubeUnavailableException
import com.deeper.download.engine.executeCancellable
import com.deeper.download.engine.fetchBounded
import com.deeper.download.platform.BrowserMode
import com.deeper.download.platform.extensionOfFileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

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
    /** The container extension the extractor announced (`mp4`, `m4a`, `opus`), for direct files only (D29): it wins over a MIME guess when the MIME is missing. */
    val extension: String? = null,
    /** True when this variant carries sound only: it must never be the default choice of a video download, and the sheet labels it as Audio. */
    val isAudioOnly: Boolean = false,
    /** Frames per second, 0 when unknown; shown with the resolution label when genuine. */
    val fps: Int = 0,
    /** Headers the file's server needs (from the video-page reader). */
    val headers: Map<String, String> = emptyMap(),
    /** Offered as an MP3: the sound is converted with ffmpeg after download. */
    val toMp3: Boolean = false,
    /**
     * Paired YouTube variants only: the second (audio) stream's URL and
     * the merged output container (`mp4`/`webm`), carried into the
     * download candidate so the engine downloads both legs and merges
     * them. Null for combined streams, audio-only variants and HLS.
     * A variant with [separateAudio] true and [audioUrl] set is a
     * complete download and must not be refused.
     */
    val audioUrl: String? = null,
    val mergeContainer: String? = null,
    /** The stable quality key and the page it came from, for fresh re-resolution after a 403/410. Null except for YouTube quality-list variants. */
    val sourceKey: String? = null,
    val sourcePage: String? = null,
    /** YouTube video variants only: the reported picture codec, shown on the format line. */
    val videoCodec: String? = null,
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
        /** True when every variant needs a separate audio track (P1 parser signalling, D08): the sheet says so distinctly instead of showing only disabled rows. */
        val needsSeparateAudio: Boolean = false,
        /** How many subtitle playlists the master lists (P1 parser signalling, D08): the sheet marks subtitles as unsupported sidecars instead of silently dropping them. */
        val subtitleCount: Int = 0,
        /** The extractor's video title, when extraction supplied one. It is the first filename source: the row name, the edit field and the saved file all come from it through [BrowserViewModel.defaultFileName]. */
        val title: String? = null,
        /** True when every variant carries sound only: the sheet shows this entry under Audio, never as a video download. */
        val audioOnly: Boolean = false,
        /** A YouTube video: the sheet lays it out as recommended, other formats, audio and advanced sources. */
        val youTube: Boolean = false,
    ) : MediaInfo
    data class StreamFailed(val reason: FailReason? = null) : MediaInfo
    data object StreamUnsupported : MediaInfo
    /** A DASH manifest (`.mpd`) in a form that cannot be saved as one complete file (several periods, or unreadable). */
    data object DashUnsupported : MediaInfo
}

/** A link a page asked to download, and whether it was a private tab's page. */
data class PageDownloadLink(val url: String, val isPrivate: Boolean)

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val deeper = app.deeperApp
    val protection = deeper.protection
    private val analyzer = LinkAnalyzer(
        deeper.httpClient,
        NewPipeYouTubeSource(deeper.httpClient, deeper.requestContextProvider),
        videoSites = deeper.videoSites,
    )
    private val youTube = NewPipeYouTubeSource(deeper.httpClient, deeper.requestContextProvider)

    /** The running private session (one temporary WebView profile shared by all open private tabs). */
    private val privateSession = com.deeper.download.browser.PrivateSession()

    /** True when the installed WebView can keep private tabs truly separate from normal ones. */
    val privateSupported: Boolean get() = com.deeper.download.platform.WebEngine.supportsPrivateProfiles()

    /** Reads and probes made for a private tab use the private profile's cookies only, checked again on every redirect hop. */
    private val privateHttp: okhttp3.OkHttpClient by lazy {
        com.deeper.download.engine.Http.newClient(
            deeper.requestContextProvider,
            com.deeper.download.core.CookieSource { url -> privateSession.cookieHeaderFor(url) },
        )
    }
    private val privateAnalyzer: LinkAnalyzer by lazy {
        LinkAnalyzer(privateHttp, NewPipeYouTubeSource(privateHttp, deeper.requestContextProvider))
    }

    private fun activeIsPrivate(): Boolean = activeTab()?.incognito == true

    /** Cookies for a request about the active tab's page, from that tab's own profile. */
    fun cookiesFor(url: String): String? =
        if (activeIsPrivate()) privateSession.cookieHeaderFor(url)
        else runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()

    private val _downloadLinks = MutableSharedFlow<PageDownloadLink>(extraBufferCapacity = 4)

    /** Links the page itself asked to download (a tapped download link). */
    val downloadLinks: SharedFlow<PageDownloadLink> = _downloadLinks.asSharedFlow()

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

    /** Saved WebView states of released and restarted tabs (normal tabs only; private state never leaves its profile). */
    private val tabStateStore = com.deeper.download.browser.TabStateStore(File(app.filesDir, "tab_states"))

    private fun newTabId(): String = "tab-${System.currentTimeMillis()}-${tabSerial++}"

    private fun stateKeyOf(tabId: String): String =
        _tabs.value.firstOrNull { it.id == tabId }?.stateKey.orEmpty()

    /** Every tab gets a state key (its id) so its WebView state can be saved and restored; older sessions saved none. */
    private fun withStateKeys(tabs: List<BrowserTabState>): List<BrowserTabState> =
        tabs.map { if (it.stateKey.isEmpty()) it.copy(stateKey = it.id) else it }

    /** The active tab's controller, created on first use and rebuilt after a memory release. Everything that used to talk to the one controller talks to this. */
    val controller: BrowserController
        get() {
            val id = _activeTabId.value
            val created = controllers.getOrPut(id) { createController(id) }
            created.ensureWebView(tabStateStore, stateKeyOf(id))
            return created
        }

    /** The active tab's state record, for the screen (incognito marker, desktop flag, zoom). */
    fun activeTab(): BrowserTabState? = _tabs.value.firstOrNull { it.id == _activeTabId.value }

    private fun createController(tabId: String): BrowserController {
        val tab = _tabs.value.firstOrNull { it.id == tabId }
        val created = if (tab?.incognito == true) {
            // Fail closed: a private tab is never created in the normal profile.
            check(privateSupported) { "Private profiles are not supported by this WebView" }
            val session = privateSession
            BrowserController(
                getApplication(), protection, { _downloadLinks.tryEmit(PageDownloadLink(it, isPrivate = true)) },
                profileName = session.profileName(),
                cookieManager = session.cookieManager() ?: error("No private cookie store"),
            )
        } else {
            BrowserController(getApplication(), protection, { _downloadLinks.tryEmit(PageDownloadLink(it, isPrivate = false)) })
        }
        if (tab?.incognito == true) created.applyIncognitoSettings()
        if (tab != null) {
            created.applyDesktopMode(tab.desktop)
            created.setTextZoom(tab.textZoom)
        }
        val privacy = deeper.settings.settings.value
        created.applyPrivacySettings(privacy.blockThirdPartyCookies, privacy.doNotTrack, privacy.blockCosmeticAds)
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
        // D16: a redirect/JS landing after the page start leaves the snapshot pointing at the
        // intermediate URL; refresh it when the finished URL is a different document.
        created.onPageFinished = { finishedUrl ->
            if (tabId == _activeTabId.value &&
                pageFinishedNeedsRefresh(finishedUrl, deeper.requestContextProvider.current?.pageUrl)
            ) {
                refreshRequestContext()
            }
        }
        created.onTitleChanged = {
            updateTab(tabId) { it.copy(title = created.title) }
            if (tabId == _activeTabId.value) refreshTopHistoryTitle(created)
        }
        // A page asking for a new window (target=_blank, window.open) gets a
        // real tab of the same profile instead of a silent navigation here.
        created.onNewWindowRequest = { link -> openPageInNewTab(link, tabId) }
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

    /** Opens a tab and switches to it (unless [background] or the open-in-background setting says otherwise). Returns false when the tab limit is reached. */
    fun newTab(incognito: Boolean = false, background: Boolean = false): Boolean {
        // No private tab without real isolation (the screen tells the user why).
        if (incognito && !privateSupported) return false
        val id = newTabId()
        val tab = BrowserTabState(
            id = id,
            incognito = incognito,
            desktop = defaultDesktop(),
            stateKey = id,
        )
        val updated = openBrowserTab(_tabs.value, tab) ?: return false
        _tabs.value = updated
        if (!background) {
            _activeTabId.value = tab.id
            _tabs.value = touchBrowserTab(_tabs.value, tab.id, System.currentTimeMillis())
        }
        persistBrowserData()
        refreshRequestContext()
        // A new WebView beyond the live cap releases the oldest background ones.
        releaseInactiveWebViews()
        return true
    }

    /**
     * Opens an address the page itself asked to open in a new window
     * (`target=_blank`, `window.open`) as a real browser tab that inherits the
     * source tab's profile (a private tab's window stays private). Honours the
     * tab limit — returns false so the caller loads the address in the current
     * tab — and the open-in-background setting.
     */
    fun openPageInNewTab(url: String, fromTabId: String = _activeTabId.value): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val source = _tabs.value.firstOrNull { it.id == fromTabId }
        val incognito = source?.incognito == true
        if (incognito && !privateSupported) return false
        val id = newTabId()
        val tab = BrowserTabState(
            id = id,
            incognito = incognito,
            desktop = source?.desktop ?: defaultDesktop(),
            stateKey = id,
        )
        val updated = openBrowserTab(_tabs.value, tab) ?: return false
        _tabs.value = updated
        val background = deeper.settings.settings.value.openTabsInBackground
        val target = controllers.getOrPut(tab.id) { createController(tab.id) }
        target.load(url)
        if (!background) {
            _activeTabId.value = tab.id
            _tabs.value = touchBrowserTab(_tabs.value, tab.id, System.currentTimeMillis())
        }
        persistBrowserData()
        refreshRequestContext()
        return true
    }

    // ---- Tab memory manager ----

    /**
     * Releases the WebViews of the least recently used background tabs so at
     * most [keep] stay alive; their state is saved first, so returning to
     * them restores the page. Called on system memory pressure (see init)
     * and when a new tab is opened while too many WebViews are live. Never
     * touches the visible tab, a loading tab, a fullscreen tab or a crashed
     * renderer.
     */
    fun releaseInactiveWebViews(keep: Int = LIVE_WEBVIEW_KEEP) {
        val active = _activeTabId.value
        val live = controllers.map { (id, c) ->
            com.deeper.download.core.LiveTab(
                id = id,
                lastActiveAt = _tabs.value.firstOrNull { it.id == id }?.lastActiveAt ?: 0L,
                protected = id == active || c.loading || c.customView != null || c.rendererGone || c.released,
            )
        }
        webViewsToRelease(live, keep).forEach { id ->
            controllers[id]?.releaseWebView(tabStateStore, stateKeyOf(id))
        }
    }

    // ---- Pinning, reordering, bulk close, recently closed ----

    /** Pins or unpins a tab; pinned tabs sit at the front and survive "close others" / "close to the right". */
    fun togglePin(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        _tabs.value = pinBrowserTab(_tabs.value, tabId, !tab.pinned)
        persistBrowserData()
    }

    /** Moves a tab to [targetIndex] on screen (drag reorder); pinned tabs stay in the pinned block. */
    fun moveTab(tabId: String, targetIndex: Int) {
        val updated = moveBrowserTab(_tabs.value, tabId, targetIndex)
        if (updated === _tabs.value || updated == _tabs.value) return
        _tabs.value = updated
        persistBrowserData()
    }

    /** Closes every tab except [tabId] and the pinned ones. */
    fun closeOtherTabs(tabId: String) {
        val (updated, closedIds) = closeOtherBrowserTabs(_tabs.value, tabId)
        if (closedIds.isEmpty()) return
        destroyClosed(closedIds)
        _tabs.value = withStateKeys(updated)
        if (_tabs.value.none { it.id == _activeTabId.value }) _activeTabId.value = tabId
        endPrivateSessionIfNeeded()
        persistBrowserData()
        refreshRequestContext()
    }

    /** Closes the tabs after [tabId] on screen; pinned ones stay. */
    fun closeTabsToRight(tabId: String) {
        val (updated, closedIds, nextActive) = closeBrowserTabsToRight(_tabs.value, _activeTabId.value, tabId)
        if (closedIds.isEmpty()) return
        destroyClosed(closedIds)
        _tabs.value = withStateKeys(updated)
        _activeTabId.value = nextActive
        endPrivateSessionIfNeeded()
        persistBrowserData()
        refreshRequestContext()
    }

    /** Closes all tabs (pinned included, this action is explicit) and opens a fresh blank one. */
    fun closeAllTabs() {
        destroyClosed(_tabs.value.map { it.id })
        val id = newTabId()
        _tabs.value = listOf(BrowserTabState(id = id, desktop = defaultDesktop(), stateKey = id))
        _activeTabId.value = id
        touchActive()
        // Every private tab is gone: delete the private profile. No-op when none ran.
        privateSession.end()
        persistBrowserData()
        refreshRequestContext()
    }

    private fun touchActive() {
        _tabs.value = touchBrowserTab(_tabs.value, _activeTabId.value, System.currentTimeMillis())
    }

    private fun endPrivateSessionIfNeeded() {
        if (_tabs.value.none { it.incognito }) privateSession.end()
    }

    /** Destroys the WebViews of closed tabs, deletes their saved state and remembers the normal ones in the recently-closed stack. */
    private fun destroyClosed(closedIds: List<String>) {
        _tabs.value.filter { it.id in closedIds }.forEach { tab ->
            if (!tab.incognito && tab.url.isNotBlank()) {
                _recentlyClosed.value = pushClosedTab(
                    _recentlyClosed.value,
                    com.deeper.download.core.ClosedTab(
                        com.deeper.download.core.TabSnapshot(tab.url, tab.title, tab.desktop, tab.textZoom, tab.pinned),
                        System.currentTimeMillis(),
                    ),
                )
            }
            if (tab.stateKey.isNotEmpty()) tabStateStore.delete(tab.stateKey)
            previews.remove(tab.id)
            controllers.remove(tab.id)?.destroy()
        }
    }

    private val _recentlyClosed = MutableStateFlow<List<com.deeper.download.core.ClosedTab>>(emptyList())
    val recentlyClosed: StateFlow<List<com.deeper.download.core.ClosedTab>> = _recentlyClosed.asStateFlow()

    /** Brings back the most recently closed tab (normal tabs only ever reach the stack) and reloads its address. */
    fun restoreRecentlyClosed(): Boolean {
        val (closed, rest) = popClosedTab(_recentlyClosed.value)
        if (closed == null) return false
        val snap = closed.snapshot
        val id = newTabId()
        val tab = BrowserTabState(
            id = id,
            url = snap.url,
            title = snap.title,
            desktop = snap.desktop,
            textZoom = snap.textZoom,
            pinned = snap.pinned,
            stateKey = id,
        )
        val updated = openBrowserTab(_tabs.value, tab)
        if (updated == null) {
            _recentlyClosed.value = listOf(closed) + _recentlyClosed.value
            return false
        }
        _recentlyClosed.value = rest
        _tabs.value = updated
        _activeTabId.value = tab.id
        touchActive()
        persistBrowserData()
        // The tab's saved WebView state was deleted when it closed: reload the address.
        controller.load(snap.url)
        refreshRequestContext()
        return true
    }

    /** Small pictures of tabs for the switcher; memory only. */
    val previews = androidx.compose.runtime.mutableStateMapOf<String, android.graphics.Bitmap>()

    /** Pictures the visible page before the screen leaves it. Private tabs are never captured. */
    fun capturePreview() {
        val id = _activeTabId.value
        val tab = _tabs.value.firstOrNull { it.id == id }
        if (tab?.incognito == true) {
            previews.remove(id)
            return
        }
        val current = controllers[id] ?: return
        if (current.url.isEmpty() || current.rendererGone || current.released) {
            previews.remove(id)
            return
        }
        val view = current.webView
        if (view.width <= 0 || view.height <= 0) return
        runCatching {
            val scale = 0.3f
            val shot = android.graphics.Bitmap.createBitmap(
                (view.width * scale).toInt(), (minOf(view.height, view.width * 3 / 2) * scale).toInt(),
                android.graphics.Bitmap.Config.RGB_565,
            )
            val canvas = android.graphics.Canvas(shot)
            canvas.scale(scale, scale)
            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
            view.draw(canvas)
            previews[id] = shot
        }
    }

    fun switchTab(tabId: String) {
        if (_tabs.value.none { it.id == tabId }) return
        _activeTabId.value = tabId
        _tabs.value = touchBrowserTab(_tabs.value, tabId, System.currentTimeMillis())
        val target = controllers.getOrPut(tabId) { createController(tabId) }
        target.ensureWebView(tabStateStore, stateKeyOf(tabId))
        // A crashed tab rebuilds itself instead of waiting for the user.
        if (target.rendererGone) target.recoverFromRendererGone()
        // Too many live WebViews: let the least recently used background tabs go.
        releaseInactiveWebViews()
        persistBrowserData()
        refreshRequestContext()
    }

    fun closeTab(tabId: String) {
        val closing = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val (updated, newActive) = closeBrowserTab(_tabs.value, _activeTabId.value, tabId, newTabId())
        destroyClosed(listOf(tabId))
        _tabs.value = withStateKeys(updated)
        _activeTabId.value = newActive
        // The last private tab is gone: every private WebView is destroyed above, so the private profile
        // (cookies, cache, storage, service workers) can be deleted. The normal profile is never touched.
        if (closing.incognito && updated.none { it.incognito }) {
            privateSession.end()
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

    // ---- Home screen: shortcuts and reading list (see HomeStore) ----

    private val homeStore = com.deeper.download.browser.HomeStore(File(app.filesDir, "browser_home.json"))
    private val _home = MutableStateFlow(homeStore.load())
    val home: StateFlow<com.deeper.download.browser.HomeData> = _home.asStateFlow()

    private fun updateHome(next: com.deeper.download.browser.HomeData) {
        _home.value = next
        viewModelScope.launch(Io.dispatcher) { runCatching { homeStore.save(_home.value) } }
    }

    /** Adds (null [id]) or edits a shortcut; false when the address is not valid or the grid is full. */
    fun saveShortcut(id: String?, title: String, address: String): Boolean {
        val current = _home.value.shortcuts
        val next = if (id == null) {
            addShortcut(current, "s-${System.currentTimeMillis()}", title, address)
        } else {
            editShortcut(current, id, title, address)
        } ?: return false
        updateHome(_home.value.copy(shortcuts = next))
        return true
    }

    fun deleteShortcut(id: String) = updateHome(_home.value.copy(shortcuts = removeShortcut(_home.value.shortcuts, id)))

    fun addCurrentToReadingList(): Boolean {
        val url = controller.url
        if (!url.startsWith("http")) return false
        updateHome(_home.value.copy(reading = addToReadingList(_home.value.reading, url, controller.title, System.currentTimeMillis())))
        return true
    }

    fun markRead(url: String, read: Boolean) = updateHome(_home.value.copy(reading = setRead(_home.value.reading, url, read)))

    fun deleteReadingItem(url: String) = updateHome(_home.value.copy(reading = removeFromReadingList(_home.value.reading, url)))

    /** Opens an address from outside the browser (a home-screen shortcut) without replacing the current page. */
    fun openInNewTab(url: String) {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
        val blank = activeTab()?.let { !it.incognito && it.url.isEmpty() && controller.url.isEmpty() } == true
        if (!blank) newTab()
        // At the tab limit the current tab is reused, unless it is private.
        if (!activeIsPrivate()) controller.load(url)
    }

    /** Normal tabs (never private ones) and the index of the active one among them, for a backup. */
    fun tabSnapshotsForBackup(): Pair<List<com.deeper.download.core.TabSnapshot>, Int> {
        val normal = _tabs.value.filter { !it.incognito }
        return snapshotsOf(_tabs.value) to normal.indexOfFirst { it.id == _activeTabId.value }.coerceAtLeast(0)
    }

    /**
     * Restores a backup by adding to what is here: bookmarks and folders are merged (nothing is removed or
     * duplicated), the reading list is merged, and the saved tabs are opened only when [openTabs] is set.
     * Returns how many bookmarks were added.
     */
    fun restoreFromBackup(data: com.deeper.download.core.BrowserBackupData, openTabs: Boolean): Int {
        val (merged, added) = com.deeper.download.core.mergeLibraries(_bookmarkLibrary.value, data.library)
        updateLibrary(merged)
        updateHome(_home.value.copy(reading = com.deeper.download.core.mergeReading(_home.value.reading, data.reading)))
        if (openTabs) data.tabs.forEach { openInNewTab(it.url) }
        return added
    }

    /** Closes every private tab, which also deletes the private profile. Used by Exit. */
    fun closePrivateTabs() {
        _tabs.value.filter { it.incognito }.forEach { closeTab(it.id) }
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
        // Reads the chosen search engine into the address rules before the first page is loaded.
        com.deeper.download.platform.BrowserExtras.get(getApplication())
        val (storedHistory, _) = browserStore.load()
        _history.value = storedHistory
        _bookmarkLibrary.value = browserStore.loadLibrary()
        _bookmarks.value = _bookmarkLibrary.value.toFlatBookmarks()
        // Restore the saved session: normal tabs only (incognito tabs are
        // never saved), in their saved order, with the saved active tab.
        val (snapshots, savedActive) = browserStore.loadTabs()
        val restored = restoredTabs(snapshots) { newTabId() }
        _tabs.value = withStateKeys(restored.ifEmpty { listOf(BrowserTabState(id = newTabId(), desktop = defaultDesktop())) })
        _activeTabId.value = _tabs.value[savedActive.coerceIn(0, _tabs.value.lastIndex)].id
        touchActive()
        // State files of tabs that no longer exist (closed, or a crashed run) are swept.
        tabStateStore.sweep(_tabs.value.map { it.stateKey }.toSet())
        // System memory pressure releases background tab WebViews (state saved, restored on return).
        deeper.tabMemoryHandler = { level ->
            when {
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> releaseInactiveWebViews(0)
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> releaseInactiveWebViews(1)
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> releaseInactiveWebViews(2)
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> releaseInactiveWebViews(1)
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> releaseInactiveWebViews(2)
                else -> Unit
            }
        }
        refreshRequestContext()
        // D24 (browser half): the engine asks this hook once, on a 403/410, for a fresher URL
        // for the same media. The hook itself only ever returns a same-host+path address (the
        // engine re-checks that too) or null.
        deeper.engine.refreshUrlHook = { item -> refreshDownloadUrl(item) }
        deeper.engine.headersForUrlHook = { url ->
            runCatching { controllers.values.toList().firstNotNullOfOrNull { c -> c.headersFor(url).takeIf { it.isNotEmpty() } } }
                .getOrNull().orEmpty()
        }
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
                protection.setCosmeticEnabled(s.blockCosmeticAds)
                controllers.values.forEach { it.applyPrivacySettings(s.blockThirdPartyCookies, s.doNotTrack, s.blockCosmeticAds) }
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

    private val videoPageCache = HashMap<String, MediaInfo.Stream>()
    private val videoPageLock = kotlinx.coroutines.sync.Mutex()

    /**
     * A page of a known video site (not YouTube, not a private tab): yt-dlp reads the page and the
     * sheet lists its qualities. Null when yt-dlp cannot read it; the usual scan of captured
     * addresses then runs as before. One read per page, shared by every row on it.
     */
    private suspend fun resolveVideoSitePage(): MediaInfo.Stream? {
        val page = controller.url.takeIf { it.startsWith("http") } ?: return null
        if (activeIsPrivate() || YoutubeUrls.isYouTubeUrl(page) || !deeper.videoSites.handles(page)) return null
        return videoPageLock.withLock {
            videoPageCache[page] ?: run {
                val found = deeper.videoSites.choices(page) ?: return@run null
                val variants = found.choices.map { c ->
                    StreamVariant(
                        url = c.url,
                        label = c.label,
                        estimatedBytes = c.sizeBytes,
                        separateAudio = false,
                        height = c.height,
                        isDirectFile = !c.isStream,
                        mimeType = null,
                        extension = c.extension,
                        isAudioOnly = c.isAudioOnly,
                        fps = c.fps,
                        audioUrl = c.audioUrl,
                        headers = c.headers,
                    )
                }
                val withMp3 = variants + variants.filter { it.isAudioOnly }.take(1).map {
                    it.copy(label = streamQualityLabel(0, 0, it.bandwidth, "audio/mpeg", "mp3", true), mimeType = "audio/mpeg", extension = "mp3", toMp3 = true)
                }
                MediaInfo.Stream(
                    variants = withMp3,
                    durationSeconds = 0.0,
                    fragmented = false,
                    directFiles = variants.all { it.isDirectFile },
                    title = found.title ?: cleanYouTubePageTitle(controller.title),
                    audioOnly = variants.all { it.isAudioOnly },
                ).also { videoPageCache[page] = it }
            }
        }
    }

    private suspend fun resolveSafely(media: DetectedMedia): MediaInfo = try {
        if (!YoutubeUrls.isYouTubeVideoUrl(media.url)) resolveVideoSitePage()?.let { return it }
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
        if (YoutubeUrls.isYouTubeVideoUrl(media.url)) youTube.forget(media.url)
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
        // An oversized playlist is its own failure (D15): the sheet must not report it as
        // "not a playlist" or a network error.
        is PlaylistTooLargeException -> FailReason(FailReason.Kind.PLAYLIST_TOO_LARGE)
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

    /** Re-probes every item in [items] (the media sheet's Refresh). The current page is re-offered as a YouTube entry first, so a refresh on a YouTube page re-extracts even when the entry was lost on first load. Cached YouTube extractions are forgotten first, so Refresh really re-extracts instead of returning the 5-minute cache. */
    fun refreshInfo(items: List<DetectedMedia>) {
        controller.ensureYouTubeEntry()
        items.forEach { item ->
            if (YoutubeUrls.isYouTubeVideoUrl(item.url)) youTube.forget(item.url)
            started.remove(item.url)
        }
        items.forEach { ensureInfo(it) }
    }

    /**
     * The name the file would actually be saved as, including the
     * destination folder's duplicate numbering (`(1)`) when the default
     * or edited name is already taken there. Display-only: the download
     * itself still goes through [defaultFileName] and the engine, which
     * apply the same saver rule at save time. Null when the name cannot
     * be computed yet. Never throws: a preview failure falls back to
     * the name without destination numbering.
     */
    suspend fun previewSavedName(media: DetectedMedia, variant: StreamVariant? = null, nameOverride: String? = null): String? {
        val defaultName = defaultFileName(media, variant) ?: return null
        val takenNames = deeper.engine.items.value.map { it.fileName }.toSet()
        val name = applyNameOverride(defaultName, nameOverride, takenNames)
        val info = _info.value[media.url]
        val category = when {
            variant?.isAudioOnly == true -> FileCategory.AUDIO
            info is MediaInfo.Stream && info.audioOnly -> FileCategory.AUDIO
            info is MediaInfo.File -> info.candidate.category
            else -> FileCategory.VIDEO
        }
        return runCatching { deeper.engine.previewEffectiveName(name, category) }.getOrElse { name }
    }

    private suspend fun resolveFile(media: DetectedMedia): MediaInfo {
        val snapshot = context()
        val private = activeIsPrivate()
        val candidate = (if (private) privateAnalyzer else analyzer).analyze(media.url, snapshot).candidates.first()
        return MediaInfo.File(if (private) candidate.copy(isPrivate = true) else candidate)
    }

    /**
     * A YouTube video page: the extractor turns the page address into
     * stream choices through the quality list ([YouTubeQualityList]):
     * combined streams download directly, picture-only streams are
     * paired with audio and merged by the engine, and exactly one
     * audio-only choice is offered. No YouTube variant is listed
     * disabled for needing audio any more: `separateAudio` on a
     * YouTube variant is always false, and the flag now only means
     * "HLS variant with a separate audio playlist" (see
     * [resolveStream]). A live broadcast is unsupported, and an HLS
     * playlist is offered only when no combined stream survived
     * validation. Failures (age-restricted, private, sign-in) reach
     * [resolveSafely] as exceptions and show as a failed row, like any
     * other probe failure.
     */
    private suspend fun resolveYouTube(media: DetectedMedia): MediaInfo {
        // The extractor is always given the canonical watch address,
        // whatever form the entry arrived in (a WebView URL carrying
        // playlist/index parameters, an embed, a Shorts address).
        val canonicalUrl = YoutubeUrls.videoId(media.url)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: media.url
        val video = youTube.fetchBounded(canonicalUrl)
        // Only an ongoing live broadcast is unsupported. A finished
        // replay — including a just-ended POST_LIVE stream — proceeds:
        // rejecting it for its live history, or for a missing/zero
        // duration, would discard downloadable replays.
        if (video.isLive) return MediaInfo.StreamUnsupported
        val presentation = YouTubeFormats.presentation(video)
        val options = YouTubeQualityList.buildQualityList(video)
        val variants = options.map { option ->
            StreamVariant(
                url = option.url,
                label = option.label,
                estimatedBytes = option.estimatedBytes,
                separateAudio = false,
                height = option.height,
                bandwidth = option.bitrate.toLong(),
                isDirectFile = true,
                mimeType = option.mimeType,
                extension = option.extension,
                isAudioOnly = option.isAudioOnly,
                fps = option.fps,
                audioUrl = option.audioUrl,
                mergeContainer = option.mergeContainer,
                sourceKey = option.sourceKey,
                sourcePage = canonicalUrl,
                videoCodec = option.videoCodec,
            )
        }.toMutableList()
        // Picture-only MP4 streams that have an M4A sound stream to go with them are joined after
        // download (Android's own muxer), so they become ordinary rows instead of disabled ones.
        pairVideoWithAudio(presentation.options).forEach { m ->
            val i = variants.indexOfFirst { it.url == m.video.url }
            if (i >= 0) {
                val v = variants[i]
                variants[i] = v.copy(
                    separateAudio = false,
                    audioUrl = m.audio.url,
                    mimeType = if (m.video.extension.equals("webm", true)) "video/webm" else "video/mp4",
                    extension = if (m.video.extension.equals("webm", true)) "webm" else "mp4",
                    estimatedBytes = if (m.video.estimatedBytes > 0 && m.audio.estimatedBytes > 0) m.video.estimatedBytes + m.audio.estimatedBytes else -1,
                )
            }
        }
        // The best sound-only stream is also offered as an MP3 (converted with ffmpeg after download).
        variants.filter { it.isAudioOnly }.maxByOrNull { it.bandwidth }?.let { best ->
            variants += best.copy(
                label = streamQualityLabel(0, 0, best.bandwidth, "audio/mpeg", "mp3", true),
                mimeType = "audio/mpeg",
                extension = "mp3",
                toMp3 = true,
            )
        }
        // The HLS presentation is offered whenever no combined stream
        // survived — even when sound-only choices exist — so a video
        // download with picture is available instead of leaving an
        // audio-only stream as the only "video" choice.
        if (YouTubeFormats.needsHlsPresentation(presentation)) {
            variants += StreamVariant(presentation.hlsUrl!!, "", -1, false)
        }
        logYouTubeResolution(video, presentation, if (variants.isEmpty()) 0 else 1)
        if (variants.isEmpty()) return MediaInfo.Failed(FailReason(FailReason.Kind.OTHER))
        // The extractor title is the filename source (first in
        // defaultFileName's sources); the cleaned page title is the
        // fallback when extraction supplied none.
        val title = video.title ?: cleanYouTubePageTitle(controller.title)
        return MediaInfo.Stream(
            variants = variants,
            durationSeconds = (video.durationSeconds.takeIf { it > 0 } ?: 0).toDouble(),
            fragmented = false,
            directFiles = variants.all { it.isDirectFile },
            title = title,
            audioOnly = variants.all { it.isAudioOnly },
            youTube = true,
        )
    }

    /**
     * The resolution diagnostic, in the one fixed format. Counts only:
     * no URL, cookie, header, token or signed parameter is ever logged.
     * Guarded so the Android log stub in JVM unit tests cannot fail a
     * caller that never resolves.
     */
    private fun logYouTubeResolution(video: ExtractedYouTubeVideo, presentation: YouTubePresentation, mediaItemsAdded: Int) {
        runCatching {
            android.util.Log.d(
                "YouTubeExtractor",
                "YouTubeExtractor: completed / videoStreamsReturned=${video.rawVideoStreams} / audioStreamsReturned=${video.rawAudioStreams} / progressive=${video.videoStreams.size + video.audioStreams.size} / dash=${video.dashVideoStreams + video.dashAudioStreams} / hls=${if (video.hlsUrl.isNullOrBlank()) 0 else 1} / rejectedCandidates=${presentation.rejectedCount} / validatedVideo=${presentation.validatedVideo} / validatedAudio=${presentation.validatedAudio} / mediaItemsAdded=$mediaItemsAdded",
            )
        }
    }

    /** This context with the headers the page itself sent for the request added (its Referer, Origin and User-Agent). */
    private fun RequestContext.withCaptured(captured: Map<String, String>, url: String): RequestContext {
        if (captured.isEmpty()) return this
        val host = url.toHttpUrlOrNull()?.host
        return copy(extraHeaders = extraHeaders + captured, extraHeaderHosts = extraHeaderHosts + listOfNotNull(host))
    }

    /** Headers that made a stream's playlist readable after a 401/403, reused for its download. */
    private val workingHeaders = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    private fun sentHeaders(url: String): Map<String, String> = controller.headersFor(url) + workingHeaders[url].orEmpty()

    private suspend fun resolveStream(media: DetectedMedia): MediaInfo {
        // D15: the master fetch carries the page context; a variant fetch carries the master URL
        // as its chain — the same per-playlist derivation the downloader uses — so the sheet and
        // the download agree on Referer. The effective (post-redirect) URL is the parse base.
        val client = if (activeIsPrivate()) privateHttp else deeper.httpClient
        var snapshot = context().withCaptured(controller.headersFor(media.url), media.url)
        val master = try {
            fetchPlaylistText(client, snapshot, media.url, chainUrl = null)
        } catch (e: HttpFailure) {
            // 401/403 from a CDN that checks who is asking: retry as the page would, with its
            // full address as Referer and its origin as Origin, then keep what worked for the
            // variant fetches below.
            if (e.code != 403 && e.code != 401) throw e
            val page = snapshot.pageUrl ?: throw e
            val origin = RequestHeaders.originOf(page) ?: throw e
            snapshot = snapshot.copy(extraHeaders = snapshot.extraHeaders + mapOf("Referer" to page, "Origin" to origin))
            // Second chance: the media server's own address as Referer (an embedded player's frame
            // is usually served from it, and the top page address is then the wrong one).
            val own = media.url.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}" }
            val attempts = listOfNotNull(snapshot, own?.let { snapshot.copy(extraHeaders = snapshot.extraHeaders + mapOf("Referer" to "$it/", "Origin" to it)) })
            var last: HttpFailure = e
            var got: FetchedPlaylist? = null
            for ((i, ctx) in attempts.withIndex()) {
                try {
                    got = fetchPlaylistText(client, ctx, media.url, chainUrl = null)
                    workingHeaders[media.url] = ctx.extraHeaders
                    snapshot = ctx
                    break
                } catch (e2: HttpFailure) {
                    last = HttpFailure(e2.code, "retry ${i + 1}/${attempts.size} failed; first=${e.code}; " + (e2.detail ?: ""))
                }
            }
            got ?: throw last
        }
        val parsed = HlsPlaylist.parse(master.text, master.effectiveUrl)
            ?: return if (SheetRouting.isDashManifest(master.text)) {
                dashInfo(media.url, master.text, master.effectiveUrl)
            } else {
                MediaInfo.StreamFailed(FailReason.NOT_PLAYLIST)
            }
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
                val innerFetch = runCatching {
                    fetchPlaylistText(client, snapshot, sample.url, chainUrl = master.effectiveUrl)
                }.getOrNull()
                val inner = innerFetch?.let { HlsPlaylist.parse(it.text, it.effectiveUrl) as? HlsPlaylist.Media }
                if (inner != null && !inner.supported) return MediaInfo.StreamUnsupported
                val duration = inner?.durationSeconds ?: 0.0
                MediaInfo.Stream(
                    parsed.variants.map {
                        StreamVariant(it.url, qualityLabel(it.height, it.bandwidth), it.estimatedBytes(duration), it.separateAudio, it.height, it.bandwidth)
                    },
                    duration,
                    inner?.initSegmentUrl != null,
                    needsSeparateAudio = parsed.needsSeparateAudio,
                    subtitleCount = parsed.subtitleUrls.size,
                )
            }
        }
    }

    /** The qualities of a DASH manifest; the download engine fetches the picture and sound and joins them. */
    private fun dashInfo(mediaUrl: String, xml: String, effectiveUrl: String): MediaInfo {
        val manifest = parseDashManifest(xml, effectiveUrl) ?: return MediaInfo.DashUnsupported
        return when (dashProblem(manifest)) {
            DashProblem.LIVE, DashProblem.PROTECTED -> MediaInfo.StreamUnsupported
            DashProblem.MULTI_PERIOD, DashProblem.EMPTY -> MediaInfo.DashUnsupported
            null -> {
                val variants = dashChoices(manifest).map { choice ->
                    StreamVariant(
                        url = dashVariantUrl(mediaUrl, choice.key),
                        label = choice.label,
                        estimatedBytes = choice.estimatedBytes,
                        separateAudio = false,
                        height = choice.height,
                        bandwidth = choice.bandwidth,
                        mimeType = choice.mimeType,
                        extension = choice.extension,
                        isAudioOnly = choice.audioOnly,
                        sourceKey = choice.key,
                    )
                }
                if (variants.isEmpty()) {
                    MediaInfo.DashUnsupported
                } else {
                    MediaInfo.Stream(
                        variants,
                        manifest.durationSeconds ?: 0.0,
                        fragmented = true,
                        // Hides the "joined TS" note: the result is a normal MP4 or WebM.
                        directFiles = true,
                        audioOnly = variants.all { it.isAudioOnly },
                    )
                }
            }
        }
    }

    /**
     * The engine's recapture hook (D24, browser half): a fresher signed URL for the same media,
     * or null. First, the originating page, when it is still open in a tab: the page is scanned
     * again and [findFresherUrl] picks a newly signed address for the same host+path. Failing
     * that (tab closed, or an Add-Link download with no page), the link is analysed again with
     * its page context, which can surface a redirect target or a re-resolved address. A
     * different host+path is never returned: [findFresherUrl] only matches the same media key,
     * and the engine re-checks before swapping. The scan runs on the main thread (WebView);
     * the analysis runs on the caller's threads.
     */
    internal suspend fun refreshDownloadUrl(item: DownloadItem): String? {
        val fromPage = withContext(Dispatchers.Main) {
            val origin = controllers.values.firstOrNull { tabController ->
                item.referer != null && sameDocumentUrl(tabController.url, item.referer)
            } ?: return@withContext null
            origin.scanNow()
            delay(RESCAN_WAIT_MS)
            findFresherUrl(item.url, origin.media.map { it.url })
        }
        if (fromPage != null) return fromPage
        return runCatching {
            val pageContext = RequestContext(
                pageUrl = item.referer,
                userAgent = deeper.requestContextProvider.current?.userAgent,
                incognito = item.isPrivate,
            )
            val analysis = (if (item.isPrivate) privateAnalyzer else analyzer).analyze(item.url, pageContext)
            findFresherUrl(item.url, analysis.candidates.map { it.url })
        }.getOrNull()
    }

    /** Draft filename edits, keyed by [fileNameDraftKey]: kept in the ViewModel so a re-resolution of the sheet does not discard a typed name. */
    private val _nameDrafts = MutableStateFlow<Map<String, String>>(emptyMap())
    val nameDrafts: StateFlow<Map<String, String>> = _nameDrafts.asStateFlow()

    /** Sets the draft filename for one media/variant pair (an empty draft means "use the default name"). */
    fun setNameDraft(key: String, value: String) {
        _nameDrafts.update { it + (key to value) }
    }

    /** The draft filename for one media/variant pair, or null when the user has not edited it. */
    fun nameDraft(key: String): String? = _nameDrafts.value[key]?.takeIf { it.isNotBlank() }

    /**
     * The default variant of a resolved stream when the user did not pick
     * one: the first combined (picture + sound) or paired variant. A
     * sound-only variant is the default only when the entry itself is
     * sound-only — a video download must never default to an
     * audio-only stream. Variants that need a separate audio track
     * with no paired audio URL (HLS separate-audio variants) are never
     * a default.
     */
    private fun defaultStreamVariant(info: MediaInfo.Stream): StreamVariant? {
        val downloadable = info.variants.filterNot { it.separateAudio && it.audioUrl == null }
        return downloadable.firstOrNull { !it.isAudioOnly } ?: downloadable.firstOrNull()
    }

    /**
     * The filename [download] would use for this media/variant when no
     * override is given: the name the sheet shows and the editor is
     * pre-filled with. Null when the media has not resolved yet or the
     * variant needs separate audio with no paired audio URL. The one place the default name is
     * computed, so the sheet, the editor, and the download agree.
     */
    fun defaultFileName(media: DetectedMedia, variant: StreamVariant? = null): String? {
        val takenNames = deeper.engine.items.value.map { it.fileName }.toSet()
        return when (val info = _info.value[media.url]) {
            is MediaInfo.File -> {
                if (media.kind == MediaKind.VIDEO) {
                    resolvedDownloadName(
                        listOf(controller.title, media.label, urlFileName(media.url)),
                        extensionOfFileName(info.candidate.fileName),
                        existingNames = takenNames,
                    )
                } else {
                    info.candidate.fileName
                }
            }
            is MediaInfo.Stream -> {
                val chosen = variant ?: defaultStreamVariant(info) ?: return null
                if (chosen.separateAudio && chosen.audioUrl == null) return null
                val quality = chosen.label.ifBlank { qualityLabel(chosen.height, chosen.bandwidth) }
                val ext = if (chosen.isDirectFile) {
                    // D29: the extractor's own extension wins over a MIME
                    // guess when the MIME is missing (a WebM/Opus stream
                    // must not be named .mp4).
                    chosen.extension
                        ?: FileNames.extensionForMime(chosen.mimeType)
                        ?: if (chosen.mimeType?.contains("opus", ignoreCase = true) == true) "opus" else "mp4"
                } else if (isDashKey(chosen.sourceKey)) {
                    chosen.extension ?: "mp4"
                } else {
                    if (info.fragmented) "mp4" else "ts"
                }
                // The extractor's video title first, then the page title,
                // then the collector label, then the address filename —
                // never the host when a real title exists. The same
                // source order feeds the row, the editor and the saved
                // file, through this one function.
                resolvedDownloadName(
                    listOf(info.title, controller.title, media.label, urlFileName(media.url)),
                    ext,
                    qualifier = quality.ifBlank { null },
                    existingNames = takenNames,
                )
            }
            else -> null
        }
    }

    /** A YouTube entry's file name without quality or extension: what its one name editor starts from. */
    fun defaultBaseName(media: DetectedMedia): String? {
        val info = _info.value[media.url] as? MediaInfo.Stream ?: return null
        return resolvedDownloadName(listOf(info.title, controller.title, media.label, urlFileName(media.url)), "")
    }

    /** The name an edited value would actually be saved as (sanitized, extension corrected, uniquified), or null when unresolved. */
    fun correctedNameFor(media: DetectedMedia, variant: StreamVariant? = null, typed: String): String? {
        val defaultName = defaultFileName(media, variant) ?: return null
        val takenNames = deeper.engine.items.value.map { it.fileName }.toSet()
        return applyNameOverride(defaultName, typed, takenNames)
    }

    /** [defaultName] unchanged when there is no override, else the edited name through the shared naming rule. */
    private fun applyNameOverride(defaultName: String, nameOverride: String?, takenNames: Set<String>): String {
        val override = nameOverride?.takeIf { it.isNotBlank() } ?: return defaultName
        return prepareEditedName(override, extensionOfFileName(defaultName), takenNames, fallbackName = defaultName)
    }

    /** Adds a detected file, or one quality of a stream, to the downloads. Returns true when it was added. */
    fun download(media: DetectedMedia, variant: StreamVariant? = null, nameOverride: String? = null): Boolean {
        val page = controller.url.takeIf { it.startsWith("http") }
        val takenNames = deeper.engine.items.value.map { it.fileName }.toSet()
        return when (val info = _info.value[media.url]) {
            is MediaInfo.File -> {
                // The page's video is saved under the page title, cleaned — not
                // whatever name the CDN gave the file. Other files keep the
                // name the analyzer resolved for them. Either way the name
                // comes from [defaultFileName], with an edit applied on top.
                val defaultName = defaultFileName(media) ?: return false
                val candidate0 = info.candidate
                val candidate = info.candidate.copy(
                    fileName = applyNameOverride(defaultName, nameOverride, takenNames),
                    referer = page,
                    isPrivate = activeIsPrivate(),
                    headers = candidate0.headers + sentHeaders(media.url),
                )
                deeper.engine.add(listOf(candidate))
                true
            }
            is MediaInfo.Stream -> {
                // No explicit variant: the default is the first combined
                // or paired variant, never a sound-only one (see
                // defaultStreamVariant). An explicit variant tap is
                // honoured as tapped — including an audio variant the
                // user chose from an Audio row.
                val chosen = variant ?: defaultStreamVariant(info) ?: return false
                if (chosen.separateAudio && chosen.audioUrl == null) return false
                if (chosen.isDirectFile) {
                    // A YouTube stream: one plain file (combined), or a
                    // paired video+audio download the engine merges,
                    // saved under the page title and its quality, with
                    // the page as Referer (the engine adds the browser's
                    // cookies per address).
                    val defaultName = defaultFileName(media, chosen) ?: return false
                    // A YouTube entry has one typed name for all its qualities; the
                    // chosen quality's extension is applied to it.
                    val typedName = if (info.youTube) nameDraft(fileNameDraftKey(media.url, null)) else nameOverride
                    deeper.engine.add(
                        listOf(
                            Candidate(
                                url = chosen.url,
                                fileName = applyNameOverride(defaultName, typedName, takenNames),
                                mimeType = chosen.mimeType,
                                sizeBytes = chosen.estimatedBytes,
                                announcesRanges = false,
                                validator = null,
                                isStream = false,
                                referer = page,
                                isPrivate = activeIsPrivate(),
                                audioUrl = chosen.audioUrl,
                                headers = chosen.headers + sentHeaders(media.url),
                                toMp3 = chosen.toMp3,
                                mergeContainer = chosen.mergeContainer,
                                sourceKey = chosen.sourceKey,
                                sourcePage = chosen.sourcePage ?: page,
                            ),
                        ),
                    )
                    return true
                }
                val defaultName = defaultFileName(media, chosen) ?: return false
                deeper.engine.add(
                    listOf(
                        Candidate(
                            url = chosen.url,
                            fileName = applyNameOverride(defaultName, if (info.youTube) nameDraft(fileNameDraftKey(media.url, null)) else nameOverride, takenNames),
                            mimeType = if (isDashKey(chosen.sourceKey)) chosen.mimeType else if (info.fragmented) "video/mp4" else "video/mp2t",
                            sourceKey = chosen.sourceKey?.takeIf { isDashKey(it) },
                            sizeBytes = chosen.estimatedBytes,
                            announcesRanges = false,
                            validator = null,
                            isStream = true,
                            referer = page,
                            isPrivate = activeIsPrivate(),
                            headers = chosen.headers + sentHeaders(media.url),
                        ),
                    ),
                )
                true
            }
            else -> false
        }
    }

    override fun onCleared() {
        deeper.tabMemoryHandler = null
        controllers.values.forEach { it.destroy() }
        controllers.clear()
        privateSession.end()
        super.onCleared()
    }

    private companion object {
        /** The history cap from the browser spec in docs/SPEC_browser_tabs_history.md. */
        const val MAX_HISTORY = 2000

        /** Time given to the page scan (it answers asynchronously) before a retry looks for a fresher address. */
        const val RESCAN_WAIT_MS = 1200L

        /** How many background WebViews stay alive next to the visible one; the rest release under the LRU rule. */
        const val LIVE_WEBVIEW_KEEP = 3
    }
}

/** A playlist body larger than [PLAYLIST_MAX_BYTES]: an explicit failure (D15), never a silent truncation. */
internal class PlaylistTooLargeException : IOException("Playlist exceeds the $PLAYLIST_MAX_BYTES-byte cap")

/** A fetched playlist: its text plus the URL it was really fetched from (after redirects). */
internal data class FetchedPlaylist(val text: String, val effectiveUrl: String)

/** The largest playlist body the sheet reads: playlists are small text files; anything larger is not one. */
internal const val PLAYLIST_MAX_BYTES = 4 * 1024 * 1024

/**
 * Fetches one playlist for the sheet (D15). The request is tagged with the same per-playlist chain
 * derivation the downloader uses: [chainUrl] null fetches with the page context (a master), a
 * non-null [chainUrl] fetches with that playlist URL as the chain (a variant). The body is read
 * in full up to [PLAYLIST_MAX_BYTES] with an explicit [PlaylistTooLargeException] past it —
 * never silently truncated — and the call is cancellable: cancelling the caller's coroutine
 * cancels the network request ([executeCancellable]), so dismissing the sheet stops the fetch.
 * The effective (post-redirect) URL is returned as the parse base.
 */
internal suspend fun fetchPlaylistText(
    client: OkHttpClient,
    snapshot: RequestContext,
    url: String,
    chainUrl: String?,
    maxBytes: Int = PLAYLIST_MAX_BYTES,
): FetchedPlaylist {
    val context = if (chainUrl != null) snapshot.forSubrequest(chainUrl) else snapshot
    val request = Request.Builder().url(url)
        .tag(RequestContext::class.java, context)
        .build()
    return client.newCall(request).executeCancellable { resp ->
        if (!resp.isSuccessful) {
            // Names only, never values: which headers really went out on the failing request.
            val sent = resp.request.headers.names().sortedBy { it.lowercase() }.joinToString(",")
            val u = resp.request.url
            val detail = "host=${u.host} sent=[$sent] cookie=${if (resp.request.header("Cookie") != null) "yes" else "no"}" +
                " token-in-url=${if (u.query != null) "yes" else "no"} redirected=${if (resp.priorResponse != null) "yes" else "no"}" +
                " ${resp.protocol}" + (resp.header("server")?.let { " server=${it.take(24)}" } ?: "")
            throw HttpFailure(resp.code, detail)
        }
        val body = resp.body ?: throw IOException("Empty response")
        val bytes = RequestHeaders.readAtMost(body.byteStream(), maxBytes)
            ?: throw PlaylistTooLargeException()
        FetchedPlaylist(bytes.decodeToString(), resp.request.url.toString())
    }
}

/** Whether a finished page URL differs from the context snapshot's page URL enough to refresh it (D16). Fragment-only differences do not refresh. */
internal fun pageFinishedNeedsRefresh(finishedUrl: String, snapshotPageUrl: String?): Boolean =
    finishedUrl.substringBefore('#') != snapshotPageUrl?.substringBefore('#')

/** The draft-filename key for one media/variant pair (P3): the media URL plus the variant URL, so a re-resolution does not discard a typed name. */
internal fun fileNameDraftKey(mediaUrl: String, variantUrl: String?): String =
    mediaUrl + "|" + (variantUrl ?: "")

/** Whether two addresses name the same document: equal once fragments are stripped (D24 recapture tab matching). */
internal fun sameDocumentUrl(a: String?, b: String?): Boolean =
    a != null && b != null && a.substringBefore('#') == b.substringBefore('#')
