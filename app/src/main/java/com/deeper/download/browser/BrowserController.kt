package com.deeper.download.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import androidx.webkit.WebSettingsCompat
import android.view.ViewGroup
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewRenderProcess
import androidx.webkit.WebViewRenderProcessClient
import com.deeper.download.platform.WebEngine
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.deeper.download.core.FileNames
import com.deeper.download.core.YoutubeUrls
import androidx.webkit.WebViewCompat
import com.deeper.download.core.desktopUserAgent
import com.deeper.download.core.resolveAddressInput
import com.deeper.download.engine.Http
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * One web view plus everything the screen needs to know about it. Blocks ads and trackers by answering
 * their requests with nothing, drops pop-ups that nobody asked for, and notes media files it sees.
 */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
class BrowserController(
    private val context: Context,
    private val protection: ProtectionManager,
    private val onDownloadRequested: (String) -> Unit,
    /** Name of the private WebView profile this tab belongs to; null for a normal tab (default profile). */
    private val profileName: String? = null,
    /** The cookie store of this tab's profile. */
    private val cookieManager: CookieManager = CookieManager.getInstance(),
) {
    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var loading by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var customView by mutableStateOf<View?>(null)
        private set

    /** True when the last page load was stopped because of its certificate. */
    var certificateError by mutableStateOf(false)
        private set

    /** Find-in-page results: the 1-based current match and the total (both 0 while searching or when there are none). */
    var findCurrent by mutableStateOf(0)
        private set
    var findTotal by mutableStateOf(0)
        private set

    private val collector = MediaCollector()

    /** File picker, camera, microphone and location questions of this tab. */
    val interactions = PageInteractions(context, profileName != null)

    /**
     * The headers the page itself sent with each captured media request (Referer, Origin,
     * User-Agent). Many CDNs answer 403 to a playlist or file unless these match what the
     * page's own player sent, and the player's Referer is often an embed frame, not the tab
     * address. Never holds a Cookie: cookies are added per hop from the WebView store.
     */
    private val capturedHeaders = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** The headers the page sent when it requested [url], or empty when it was not seen as a request. */
    fun headersFor(url: String): Map<String, String> = capturedHeaders[url].orEmpty()

    /** Media found on the current page: from what the page requests and from what is in the page. */
    var media by mutableStateOf<List<DetectedMedia>>(emptyList())
        private set

    /** Host of the page being shown; read from background threads while requests are intercepted. */
    @Volatile
    var pageHost: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    /** Called for every entry added to the WebView's own history; the owner decides what to record. */
    var onVisit: ((url: String, isReload: Boolean) -> Unit)? = null

    /** Called when a page starts loading (main thread), after [url] is set; the owner refreshes the browser request context from it. */
    var onPageStarted: ((url: String) -> Unit)? = null

    /** Called when a page finishes loading (main thread), after [url] is set; the owner refreshes the browser request context when the finished URL differs from the snapshot's page URL (D16). */
    var onPageFinished: ((url: String) -> Unit)? = null

    /**
     * Whether the current page is playing media through its own player with no direct address
     * (a `blob:`/MSE player, D10). The sheet shows its distinct empty-player state for this.
     */
    var unresolvedPlayer by mutableStateOf(false)
        private set

    /** The document key of the last main-frame load that cleared the collector (D14). */
    private var lastClearedDocumentKey: String? = null

    /** Called when the current page's title arrives or changes. */
    var onTitleChanged: (() -> Unit)? = null

    /**
     * Called when the page asks for a new window (`target="_blank"`, `window.open`):
     * the owner opens a real browser tab for the address and returns true. Returning
     * false (or no callback) loads the address in this tab, the old behaviour.
     */
    var onNewWindowRequest: ((String) -> Boolean)? = null

    /**
     * True after [releaseWebView]: the WebView is destroyed and the tab shows
     * nothing until [ensureWebView] recreates it. The tab record (address,
     * title, modes) is untouched, so a released tab looks normal in the switcher.
     */
    var released by mutableStateOf(false)
        private set

    /** Per-tab modes, kept so a WebView rebuilt after a renderer crash comes back configured the same way. */
    private var desktopMode = false
    private var textZoomPercent = 100
    private var incognitoSettings = false
    private var blockThirdParty = false

    /** True while the page's renderer process is gone: the screen shows a recovery card instead of the dead WebView. */
    var rendererGone by mutableStateOf(false)
        private set

    /** True while the renderer does not answer (where the provider can tell). The page keeps its state. */
    var unresponsive by mutableStateOf(false)
        private set

    private var renderer: WebViewRenderProcess? = null

    /** Applies protection switches that changed while a page is open (cosmetic rules, site allow-list, script switch). */
    private val policyListener = Runnable { main.post { refreshProtection() } }

    private var dntScript: androidx.webkit.ScriptHandler? = null
    private var cosmeticOn = true
    private var jsRetryFor: String? = null

    var webView: WebView by mutableStateOf(createWebView())
        private set

    private fun createWebView(): WebView = WebView(context).apply {
        // The profile must be chosen before anything else touches this WebView.
        if (profileName != null) WebViewCompat.setProfile(this, profileName)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(true) // only answers after the user allows it, see PageInteractions
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        // Safe Browsing stays on wherever the provider supports it.
        if (WebEngine.supported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
        }
        webViewClient = Client()
        webChromeClient = Chrome()
        // Only http(s) addresses reach the download manager; file:, content:, javascript: and the like are dropped here.
        setDownloadListener { link, _, _, _, _ -> if (ExternalLinks.isDownloadAddress(link)) main.post { onDownloadRequested(link) } }
        setFindListener { activeMatch, matches, done ->
            if (done) {
                findTotal = matches
                findCurrent = if (matches > 0) activeMatch + 1 else 0
            }
        }
        if (WebEngine.supported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)) {
            WebViewCompat.setWebViewRenderProcessClient(this, { task -> main.post(task) }, RenderClient())
        }
        if (incognitoSettings) settings.saveFormData = false
        if (textZoomPercent != 100) settings.textZoom = textZoomPercent
        if (desktopMode) settings.userAgentString = desktopUserAgent(providerUserAgent)
        if (blockThirdParty) cookieManager.setAcceptThirdPartyCookies(this, false)
        // Service workers make requests no tab callback sees; give their profile the same policy.
        ServiceWorkerGuard.install(protection, profileName)
        protection.addPolicyListener(policyListener)
        applyDoNotTrackScript(this)
    }

    /** The provider's own mobile User-Agent, read before any change; desktop mode is derived from it. */
    private val providerUserAgent: String = webView.settings.userAgentString ?: Http.userAgent

    // ---- Commands ----

    fun load(input: String) {
        // The address bar rules live in the tested core function: a link loads
        // as-is, a bare domain gets https, everything else becomes a Google search.
        if (input.isBlank()) return
        failed = false
        val target = resolveAddressInput(input)
        applyScriptSwitch(webView, UrlInput.hostOf(target))
        webView.loadUrl(target, if (doNotTrack) DNT_HEADERS else emptyMap())
    }

    fun reloadOrStop() {
        if (loading) webView.stopLoading() else webView.reload()
    }

    fun reload() {
        webView.reload()
    }

    // ---- Find in page ----

    fun findAll(query: String) {
        if (query.isEmpty()) {
            clearFind()
            return
        }
        findCurrent = 0
        findTotal = 0
        webView.findAllAsync(query)
    }

    fun findNext(forward: Boolean) {
        webView.findNext(forward)
    }

    fun clearFind() {
        webView.clearMatches()
        findCurrent = 0
        findTotal = 0
    }

    // ---- Per-tab modes ----

    /**
     * Desktop mode: a desktop user agent (built from the WebView's current one by the tested
     * core helper, D36) with the wide viewport the settings already enable. The caller reloads
     * when it wants the change to take effect. The desktop UA is derived from the WebView's
     * *current* `userAgentString` at toggle time, so it tracks WebView updates; the pure helper
     * falls back to a fixed desktop agent only when the live UA is unreadable or
     * unrecognisable. The UA is never changed mid-download: downloads capture it per request
     * context.
     */
    fun applyDesktopMode(desktop: Boolean) {
        desktopMode = desktop
        webView.settings.userAgentString =
            if (desktop) desktopUserAgent(providerUserAgent) else providerUserAgent
    }

    fun setTextZoom(percent: Int) {
        textZoomPercent = percent
        webView.settings.textZoom = percent
    }

    /**
     * Incognito tab settings: no saved form data. Real isolation comes from the private profile
     * (see [PrivateSession]), not from settings. Applied before the tab's first load.
     */
    fun applyIncognitoSettings() {
        incognitoSettings = true
        webView.settings.saveFormData = false
    }

    /** Whether main-frame loads from this tab carry the DNT header; set by [applyPrivacySettings]. */
    private var doNotTrack = false

    /**
     * Applies the stored privacy settings to this tab's WebView: third-party
     * cookies are refused when [blockThirdPartyCookies] is set, and
     * main-frame loads through [load] send a "DNT: 1" header when
     * [doNotTrack] is set. (In-page navigations are the WebView's own; the
     * header covers loads the app itself starts.)
     */
    fun applyPrivacySettings(blockThirdPartyCookies: Boolean, doNotTrack: Boolean, cosmeticAds: Boolean = true) {
        blockThirdParty = blockThirdPartyCookies
        cookieManager.setAcceptThirdPartyCookies(webView, !blockThirdPartyCookies)
        this.doNotTrack = doNotTrack
        cosmeticOn = cosmeticAds
        applyDoNotTrackScript(webView)
        refreshProtection()
    }

    /**
     * Do Not Track is a request, not a guarantee: sites may ignore it. It is sent as a header on every
     * main-frame load the browser starts or a link tap starts, and `navigator.doNotTrack` reads "1" in every
     * page (a script that runs before the page's own) where the WebView supports document-start scripts.
     * Sub-resource and redirect requests cannot carry the header; Android gives apps no hook for them.
     */
    private fun applyDoNotTrackScript(view: WebView) {
        runCatching { dntScript?.remove() }
        dntScript = null
        if (!doNotTrack || !WebEngine.supported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        dntScript = runCatching {
            WebViewCompat.addDocumentStartJavaScript(
                view,
                "try{Object.defineProperty(Navigator.prototype,'doNotTrack',{get:function(){return '1'},configurable:true})}catch(e){}",
                setOf("*"),
            )
        }.getOrNull()
    }

    /**
     * Re-applies everything that depends on the protection policy to the page already on screen: the hidden-ad
     * style is added or removed, and the per-site script switch is applied (reloading when it changed).
     */
    fun refreshProtection() {
        if (rendererGone) return
        injectCosmetic(webView)
        val host = pageHost
        if (webView.settings.javaScriptEnabled != protection.isJavaScriptAllowed(host)) {
            applyScriptSwitch(webView, host)
            webView.reload()
        }
    }

    /** Turns JavaScript on or off for the next load, following the user's per-site switch. */
    private fun applyScriptSwitch(view: WebView, host: String?) {
        val allowed = protection.isJavaScriptAllowed(host)
        if (view.settings.javaScriptEnabled != allowed) view.settings.javaScriptEnabled = allowed
    }

    fun goBack() {
        if (webView.canGoBack()) webView.goBack()
    }

    fun goForward() {
        if (webView.canGoForward()) webView.goForward()
    }

    fun exitFullscreen() {
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        customView = null
    }

    fun setActive(active: Boolean) {
        if (rendererGone) return
        if (active) {
            webView.onResume()
            webView.resumeTimers()
        } else {
            webView.onPause()
        }
    }

    fun destroy() {
        // No delayed page scan may run against a destroyed WebView.
        main.removeCallbacksAndMessages(null)
        protection.removePolicyListener(policyListener)
        if (rendererGone || released) return // already destroyed
        interactions.release()
        webView.stopLoading()
        webView.destroy()
    }

    /**
     * Releases this tab's WebView under memory pressure. The page's state
     * (history, scroll position, form data) is saved to [store] under [key]
     * first, so [ensureWebView] brings the tab back where it was. Normal tabs
     * only save state; a private tab's state never leaves its profile, so it
     * is simply reloaded on return. Refused while the page is loading or in
     * fullscreen, after a renderer crash (already handled), and for the
     * visible tab (the caller checks).
     */
    fun releaseWebView(store: TabStateStore, key: String) {
        if (released || rendererGone) return
        if (loading || customView != null) return
        if (profileName == null && key.isNotEmpty() && url.startsWith("http")) {
            val state = android.os.Bundle()
            runCatching { webView.saveState(state) }
            if (!state.isEmpty) store.save(key, state)
        }
        main.removeCallbacksAndMessages(null)
        exitFullscreen()
        interactions.release()
        val dead = webView
        (dead.parent as? ViewGroup)?.removeView(dead)
        dead.stopLoading()
        dead.destroy()
        released = true
        loading = false
        progress = 0f
    }

    /**
     * Recreates the WebView after [releaseWebView]: the saved state when there
     * is one (the page comes back with its scroll position, usually from
     * cache), the last address as a plain load otherwise.
     */
    fun ensureWebView(store: TabStateStore, key: String) {
        if (!released) return
        webView = createWebView()
        released = false
        failed = false
        val restored = profileName == null && key.isNotEmpty() &&
            store.load(key)?.let { state ->
                runCatching { webView.restoreState(state) }.isSuccess
            } == true
        if (!restored && url.startsWith("http")) webView.loadUrl(url)
    }

    // ---- Media and cosmetic helpers ----

    private fun syncState(view: WebView) {
        canGoBack = view.canGoBack()
        canGoForward = view.canGoForward()
    }

    private fun refreshMedia() {
        media = collector.listed
        unresolvedPlayer = collector.hasBlobOnlyPlayer
    }

    /** Hides the quality playlists of a stream that is already listed. */
    fun hideMedia(urls: Collection<String>) {
        collector.hide(urls)
        refreshMedia()
    }

    /** Empties the media list on demand (the media sheet's Clear all). */
    fun clearMedia() {
        collector.clear()
        media = emptyList()
        unresolvedPlayer = false
    }

    /** The browser's own User-Agent, sent with requests the app makes for this page's media. */
    val userAgent: String get() = webView.settings.userAgentString ?: providerUserAgent

    /** Looks at the page again, for players that appear after it has loaded. */
    fun scanNow() = scanForMedia(webView)

    private fun injectCosmetic(view: WebView) {
        // Off (switch, site exception or protection) means the style is taken out again, not just not added.
        if (!cosmeticOn || !protection.cosmeticEnabled.value || !protection.isActiveFor(pageHost)) {
            view.evaluateJavascript("(function(){var s=document.getElementById('__deeper_css');if(s)s.remove()})()", null)
            return
        }
        val selectors = protection.engine.cosmeticSelectors(pageHost)
        if (selectors.isEmpty()) {
            view.evaluateJavascript("(function(){var s=document.getElementById('__deeper_css');if(s)s.remove()})()", null)
            return
        }
        val css = selectors.joinToString("") { "$it{display:none!important}" }
        view.evaluateJavascript(
            "(function(){var s=document.getElementById('__deeper_css')||document.createElement('style');" +
                "s.id='__deeper_css';s.textContent=${JSONObject.quote(css)};" +
                "if(!s.parentNode)(document.head||document.documentElement).appendChild(s)})()",
            null,
        )
    }

    private fun scanForMedia(view: WebView) {
        // The page scan cannot see YouTube streams (the player is a blob
        // player with ciphered addresses), so a YouTube page is re-offered
        // on every scan — including the delayed scans and the sheet's
        // refresh — not only on navigation callbacks. Re-offering is
        // idempotent: the collector lists each address once, and a later
        // offer carrying the real page title refreshes a bare-host label.
        ensureYouTubeEntry()
        view.evaluateJavascript(PageScan.SCRIPT) { raw ->
            // Items seen only in the page's network log still obey the blocker: a blocked ad host is never offered.
            val found = PageScan.parse(raw).filter { m ->
                m.source != "perf" || !protection.isActiveFor(pageHost) ||
                    protection.engine.check(m.url, pageHost, ResourceType.MEDIA) == null
            }
            if (found.isNotEmpty() && collector.addPage(found, title.ifBlank { null })) refreshMedia()
        }
    }

    /** (Re-)offers the current page as a YouTube entry when it is a YouTube video page. Safe to call repeatedly: the collector dedups by address. */
    fun ensureYouTubeEntry() {
        offerYouTubeMedia(webView?.url ?: url)
    }

    /**
     * A YouTube video page is its own media entry: its streams live in the
     * player's JavaScript state, so neither the page's requests (ciphered
     * `googlevideo` addresses, `blob:` playback) nor the page scan can see
     * them. The view model resolves this entry through the extractor
     * instead of probing the address. Offered on every page finish and
     * history update, so in-page navigation to another video is caught
     * too; the collector lists each address once.
     */
    private fun offerYouTubeMedia(link: String) {
        if (!YoutubeUrls.isYouTubeVideoUrl(link)) return
        val label = title.takeIf { it.isNotBlank() }?.let { FileNames.sanitize(it) }
            ?: UrlInput.hostOf(link).orEmpty()
        if (collector.addDetected(DetectedMedia(link, MediaKind.VIDEO, label, source = MediaSource.PLAYER))) {
            refreshMedia()
        }
    }

    private fun typeOf(request: WebResourceRequest): ResourceType {
        val path = request.url.path.orEmpty().lowercase()
        return when (path.substringAfterLast('.', "")) {
            "js", "mjs" -> ResourceType.SCRIPT
            "css" -> ResourceType.STYLESHEET
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp" -> ResourceType.IMAGE
            "woff", "woff2", "ttf", "otf" -> ResourceType.FONT
            in MEDIA_EXT -> ResourceType.MEDIA
            else -> {
                val accept = request.requestHeaders["Accept"].orEmpty()
                when {
                    accept.startsWith("image/") -> ResourceType.IMAGE
                    accept.startsWith("text/css") -> ResourceType.STYLESHEET
                    else -> ResourceType.OTHER
                }
            }
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val link = request.url.toString()
            // Protection first (D37): a request from a blocked host is answered with nothing and
            // is never classified as media, so a blocked ad/tracker address cannot reach the
            // sheet. Classification only runs for allowed hosts, and only for GET requests — a
            // POST-only address is not downloadable with a plain GET probe.
            val host = pageHost
            val blockedKind = if (!request.isForMainFrame) {
                protection.decide(link, host, typeOf(request))
            } else if (request.method.equals("GET", true)) {
                // A whole page is only stopped by a rule that says so ($document); a plain host rule is not enough.
                protection.decide(link, host, ResourceType.DOCUMENT, explicitType = true)
            } else {
                null
            }
            if (shouldClassifyMediaRequest(request.method, blockedKind != null) &&
                MediaClassifier.fromRequest(link) != null
            ) {
                val sent = request.requestHeaders.orEmpty()
                    .filterKeys { k -> k.equals("Referer", true) || k.equals("Origin", true) || k.equals("User-Agent", true) }
                    .filterValues { it.isNotBlank() }
                if (sent.isNotEmpty()) {
                    if (capturedHeaders.size >= 400) capturedHeaders.clear()
                    capturedHeaders[link] = sent
                }
                main.post { if (collector.addRequest(link)) refreshMedia() }
            }
            if (blockedKind != null) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") {
                // A page that sends you to a known ad host on its own, without a tap, is a redirect ad.
                val target = request.url.toString()
                if (request.isForMainFrame && !request.hasGesture() && !request.isRedirect && protection.decidePopup(target, pageHost)) {
                    return true
                }
                if (request.isForMainFrame) {
                    applyScriptSwitch(view, request.url.host?.lowercase())
                    // Link taps carry the DNT header too (redirects cannot: the WebView offers no way to add it).
                    if (doNotTrack && request.method.equals("GET", true) && !request.isRedirect &&
                        request.requestHeaders.orEmpty().keys.none { it.equals("DNT", true) }
                    ) {
                        view.loadUrl(target, DNT_HEADERS)
                        return true
                    }
                }
                return false
            }
            if (request.hasGesture()) openExternally(request.url)
            else if (protection.blocksUnrequestedWindows(pageHost)) protection.recordPopup(pageHost)
            return true
        }

        override fun onPageStarted(view: WebView, link: String, favicon: Bitmap?) {
            url = link
            pageHost = UrlInput.hostOf(link)
            // A page reached some way the script switch could not see first (redirect, restore): fix it and reload once.
            if (view.settings.javaScriptEnabled != protection.isJavaScriptAllowed(pageHost) && jsRetryFor != link) {
                jsRetryFor = link
                applyScriptSwitch(view, pageHost)
                view.stopLoading()
                view.reload()
                return
            }
            loading = true
            failed = false
            certificateError = false
            // D14: redirects, reloads and consent hops fire this again for the same document.
            // Only a genuinely different document wipes what was captured; a repeated start
            // for the same address keeps it. The YouTube entry is re-offered here too, so the
            // sheet can resolve through the extractor before the page finishes (idempotent:
            // the collector lists each address once).
            val key = pageDocumentKey(link)
            if (key != lastClearedDocumentKey) {
                lastClearedDocumentKey = key
                collector.clear()
                media = emptyList()
                unresolvedPlayer = false
            }
            offerYouTubeMedia(link)
            syncState(view)
            onPageStarted?.invoke(link)
        }

        override fun onPageCommitVisible(view: WebView, link: String) {
            injectCosmetic(view)
        }

        override fun onPageFinished(view: WebView, link: String) {
            url = link
            loading = false
            syncState(view)
            injectCosmetic(view)
            scanForMedia(view)
            offerYouTubeMedia(link)
            // D16: the finished URL may differ from the started one (meta-refresh / JS redirect
            // landing after onPageStarted); the owner refreshes the context snapshot from it.
            onPageFinished?.invoke(link)
            // Players are often created a moment after the page loads.
            main.postDelayed({ if (view.url == link) scanForMedia(view) }, 2500)
            main.postDelayed({ if (view.url == link) scanForMedia(view) }, 6000)
        }

        override fun doUpdateVisitedHistory(view: WebView, link: String, isReload: Boolean) {
            url = link
            syncState(view)
            offerYouTubeMedia(link)
            onVisit?.invoke(link, isReload)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failed = true
        }

        /** A certificate problem always stops the load; the app never offers to continue past it. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            failed = true
            // Sub-resources can fail too; only the page itself changes the address-bar indicator.
            if (error.url == url) certificateError = true
        }

        @RequiresApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Returning true keeps the app alive. Each WebView that shared the renderer gets its own call.
            if (view === webView) handleRendererGone() else runCatching { view.destroy() }
            return true
        }
    }

    private inner class RenderClient : WebViewRenderProcessClient() {
        override fun onRenderProcessUnresponsive(view: WebView, renderer: WebViewRenderProcess?) {
            if (view !== webView) return
            this@BrowserController.renderer = renderer
            unresponsive = true
        }

        override fun onRenderProcessResponsive(view: WebView, renderer: WebViewRenderProcess?) {
            if (view !== webView) return
            unresponsive = false
        }
    }

    /** The renderer died: drop the dead WebView and its work, keep the last address and title for recovery. */
    private fun handleRendererGone() {
        val dead = webView
        main.removeCallbacksAndMessages(null)
        protection.removePolicyListener(policyListener)
        exitFullscreen()
        loading = false
        progress = 0f
        unresponsive = false
        renderer = null
        collector.clear()
        media = emptyList()
        rendererGone = true
        interactions.release()
        (dead.parent as? ViewGroup)?.removeView(dead)
        runCatching { dead.destroy() }
    }

    /** Rebuilds the WebView after a renderer crash and reloads the last address. Only ever started by the user. */
    fun recoverFromRendererGone() {
        if (!rendererGone) return
        val target = url
        webView = createWebView()
        rendererGone = false
        failed = false
        if (target.startsWith("http")) webView.loadUrl(target)
    }

    /** Ends a renderer that stopped answering, when the provider allows it. Tabs that shared it recover separately. */
    fun terminateUnresponsiveRenderer() {
        if (!WebEngine.supported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)) return
        runCatching { renderer?.terminate() }
    }

    val canTerminateRenderer: Boolean
        get() = renderer != null && WebEngine.supported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)

    /** Debug builds only: crashes this tab's renderer so recovery can be tested. Not reachable from the UI. */
    fun debugCrashRenderer() {
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        webView.loadUrl("chrome://crash")
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress = newProgress / 100f
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            // Private tabs leave nothing behind, icons included.
            if (icon != null && profileName == null) FaviconStore.put(context, view.url ?: url, icon)
        }

        override fun onReceivedTitle(view: WebView, received: String?) {
            title = received.orEmpty()
            onTitleChanged?.invoke()
            // The title usually arrives after the navigation callbacks
            // that first offered the YouTube entry — often with only the
            // bare host as its label. Re-offering now lets the collector
            // refresh that label with the real video title, so the sheet
            // row and the filename carry the title, not the host.
            offerYouTubeMedia(view.url ?: url)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: android.webkit.ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams?,
        ): Boolean = interactions.onShowFileChooser(filePathCallback, fileChooserParams)

        override fun onPermissionRequest(request: android.webkit.PermissionRequest) = interactions.onPermissionRequest(request)

        override fun onPermissionRequestCanceled(request: android.webkit.PermissionRequest) = interactions.onPermissionRequestCanceled(request)

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback) =
            interactions.onGeolocationPrompt(origin, callback)

        override fun onGeolocationPermissionsHidePrompt() = interactions.onGeolocationHide()

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            customViewCallback?.onCustomViewHidden()
            customView = view
            customViewCallback = callback
        }

        override fun onHideCustomView() {
            customView = null
            customViewCallback = null
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture && protection.blocksUnrequestedWindows(pageHost)) {
                protection.recordPopup(pageHost)
                return false
            }
            // Open the new window's address in this same view, unless it is a known ad address.
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val holder = WebView(context)
            // A private tab's pop-up must stay in the private profile.
            if (profileName != null) WebViewCompat.setProfile(holder, profileName)
            var holderDone = false
            val release = Runnable {
                if (!holderDone) {
                    holderDone = true
                    holder.destroy()
                }
            }
            holder.webViewClient = object : WebViewClient() {
                @RequiresApi(Build.VERSION_CODES.O)
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    main.removeCallbacks(release)
                    release.run()
                    return true
                }

                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    handleNewWindow(request.url)
                    main.removeCallbacks(release)
                    release.run()
                    return true
                }
            }
            // A window that never navigates must not keep a WebView alive.
            main.postDelayed(release, 15_000)
            transport.webView = holder
            resultMsg.sendToTarget()
            return true
        }
    }

    private fun handleNewWindow(target: Uri) {
        val link = target.toString()
        val scheme = target.scheme?.lowercase()
        main.post {
            if (scheme != "http" && scheme != "https") {
                openExternally(target)
            } else if (protection.decidePopup(link, pageHost)) {
                // blocked and counted
            } else {
                // A new window becomes a real tab (foreground or background, the
                // owner decides). When no tab can be opened — the tab limit — the
                // address loads in this tab, as before.
                val opened = onNewWindowRequest?.invoke(link) == true
                if (!opened) webView.loadUrl(link)
            }
        }
    }

    private fun openExternally(uri: Uri) {
        if (ExternalLinks.isBlockedScheme(uri.scheme)) return
        runCatching {
            val intent = if (uri.scheme == "intent") {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                    component = null
                    selector = null
                    // A page must not hand over file access or other permission flags, nor attach clip data.
                    flags = 0
                    clipData = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, uri)
            }
            if (!ExternalLinks.isSafeIntentTarget(intent.`package`, intent.data?.scheme, context.packageName)) return
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private companion object {
        val DNT_HEADERS = mapOf("DNT" to "1")
        val MEDIA_EXT = setOf("mp4", "m4v", "webm", "mkv", "mov", "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    }
}

/**
 * What counts as a new document (D14): two page loads of the same
 * document must not clear the media collected so far. For a YouTube
 * watch page the document is the video itself — YouTube's single-page
 * navigation, consent and tracking redirects re-issue the same video
 * under different queries, and treating each hop as a new document
 * wipes the extracted entry before the sheet ever sees it. A different
 * video id is still a different document. Other pages keep the previous
 * rule: the address without its fragment, with the query part of the
 * identity, while a fragment-only change and a repeated start for the
 * same address are not new documents.
 */
internal fun pageDocumentKey(url: String): String {
    val videoId = YoutubeUrls.videoId(url.trim())
    return if (videoId != null) "youtube:$videoId" else url.trim().substringBefore('#')
}

/** Whether a subresource request may be classified as media (D37): GET requests on allowed hosts only. */
internal fun shouldClassifyMediaRequest(method: String?, blocked: Boolean): Boolean =
    !blocked && method.equals("GET", ignoreCase = true)
