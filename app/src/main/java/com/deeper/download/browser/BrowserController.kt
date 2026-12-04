package com.deeper.download.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.net.http.SslError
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
@SuppressLint("SetJavaScriptEnabled")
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

    /** Find-in-page results: the 1-based current match and the total (both 0 while searching or when there are none). */
    var findCurrent by mutableStateOf(0)
        private set
    var findTotal by mutableStateOf(0)
        private set

    private val collector = MediaCollector()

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

    /** Called when the current page's title arrives or changes. */
    var onTitleChanged: (() -> Unit)? = null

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
            setGeolocationEnabled(false)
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
        setDownloadListener { link, _, _, _, _ -> main.post { onDownloadRequested(link) } }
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
    }

    /** The provider's own mobile User-Agent, read before any change; desktop mode is derived from it. */
    private val providerUserAgent: String = webView.settings.userAgentString ?: Http.userAgent

    // ---- Commands ----

    fun load(input: String) {
        // The address bar rules live in the tested core function: a link loads
        // as-is, a bare domain gets https, everything else becomes a Google search.
        if (input.isBlank()) return
        failed = false
        webView.loadUrl(
            resolveAddressInput(input),
            if (doNotTrack) mapOf("DNT" to "1") else emptyMap(),
        )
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
     * Desktop mode: a desktop user agent (built from the app's mobile one by
     * the tested core helper) with the wide viewport the settings already
     * enable. The caller reloads when it wants the change to take effect.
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
    fun applyPrivacySettings(blockThirdPartyCookies: Boolean, doNotTrack: Boolean) {
        blockThirdParty = blockThirdPartyCookies
        cookieManager.setAcceptThirdPartyCookies(webView, !blockThirdPartyCookies)
        this.doNotTrack = doNotTrack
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
        if (rendererGone) return // already destroyed
        webView.stopLoading()
        webView.destroy()
    }

    // ---- Media and cosmetic helpers ----

    private fun syncState(view: WebView) {
        canGoBack = view.canGoBack()
        canGoForward = view.canGoForward()
    }

    private fun refreshMedia() {
        media = collector.listed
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
    }

    /** The browser's own User-Agent, sent with requests the app makes for this page's media. */
    val userAgent: String get() = webView.settings.userAgentString ?: providerUserAgent

    /** Looks at the page again, for players that appear after it has loaded. */
    fun scanNow() = scanForMedia(webView)

    private fun injectCosmetic(view: WebView) {
        if (!protection.isActiveFor(pageHost)) return
        val selectors = protection.engine.cosmeticSelectors(pageHost)
        if (selectors.isEmpty()) return
        val css = selectors.joinToString("") { "$it{display:none!important}" }
        view.evaluateJavascript(
            "(function(){var s=document.getElementById('__deeper_css')||document.createElement('style');" +
                "s.id='__deeper_css';s.textContent=${JSONObject.quote(css)};" +
                "(document.head||document.documentElement).appendChild(s)})()",
            null,
        )
    }

    private fun scanForMedia(view: WebView) {
        view.evaluateJavascript(PageScan.SCRIPT) { raw ->
            val found = PageScan.parse(raw)
            if (found.isNotEmpty() && collector.addPage(found, title.ifBlank { null })) refreshMedia()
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
            if (MediaClassifier.fromRequest(link) != null) {
                main.post { if (collector.addRequest(link)) refreshMedia() }
            }
            if (request.isForMainFrame) return null
            val host = pageHost
            if (!protection.isActiveFor(host)) return null
            val kind = protection.engine.check(link, host, typeOf(request)) ?: return null
            protection.record(kind)
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") {
                // A page that sends you to a known ad host on its own, without a tap, is a redirect ad.
                val target = request.url.toString()
                if (request.isForMainFrame && !request.hasGesture() && !request.isRedirect && protection.isActiveFor(pageHost)) {
                    val kind = protection.engine.check(target, pageHost, ResourceType.DOCUMENT)
                    if (kind != null) {
                        protection.recordPopup()
                        return true
                    }
                }
                return false
            }
            if (request.hasGesture()) openExternally(request.url)
            else if (protection.isActiveFor(pageHost)) protection.recordPopup()
            return true
        }

        override fun onPageStarted(view: WebView, link: String, favicon: Bitmap?) {
            url = link
            pageHost = UrlInput.hostOf(link)
            loading = true
            failed = false
            collector.clear()
            media = emptyList()
            syncState(view)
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
            // Players are often created a moment after the page loads.
            main.postDelayed({ if (view.url == link) scanForMedia(view) }, 2500)
            main.postDelayed({ if (view.url == link) scanForMedia(view) }, 6000)
        }

        override fun doUpdateVisitedHistory(view: WebView, link: String, isReload: Boolean) {
            url = link
            syncState(view)
            onVisit?.invoke(link, isReload)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failed = true
        }

        /** A certificate problem always stops the load; the app never offers to continue past it. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            failed = true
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
        exitFullscreen()
        loading = false
        progress = 0f
        unresponsive = false
        renderer = null
        collector.clear()
        media = emptyList()
        rendererGone = true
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

        override fun onReceivedTitle(view: WebView, received: String?) {
            title = received.orEmpty()
            onTitleChanged?.invoke()
        }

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
            val active = protection.isActiveFor(pageHost)
            if (!isUserGesture && active) {
                protection.recordPopup()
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
            } else if (protection.isActiveFor(pageHost) && protection.engine.check(link, pageHost, ResourceType.DOCUMENT) != null) {
                protection.recordPopup()
            } else {
                webView.loadUrl(link)
            }
        }
    }

    private fun openExternally(uri: Uri) {
        runCatching {
            val intent = if (uri.scheme == "intent") {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                    component = null
                    selector = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, uri)
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private companion object {
        val MEDIA_EXT = setOf("mp4", "m4v", "webm", "mkv", "mov", "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    }
}
