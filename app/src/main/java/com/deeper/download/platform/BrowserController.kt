package com.deeper.download.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.deeper.download.core.BrowserInput
import com.deeper.download.core.MediaKind
import com.deeper.download.core.MediaSniffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream

/** What the address bar and toolbar need to know about the current page. */
data class PageInfo(
    /** Empty while the browser home is showing. */
    val url: String = "",
    val title: String = "",
    val progress: Int = 0,
    val loading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    /** Set when the main page failed to load. */
    val error: PageError? = null,
) {
    val isHome: Boolean get() = url.isEmpty()
    val isSecure: Boolean get() = url.startsWith("https://", ignoreCase = true)
    val host: String? get() = BrowserInput.hostOf(url)
}

data class PageError(val code: Int, val failingUrl: String)

data class DetectedMedia(val url: String, val kind: MediaKind)

/** Everything found on the current page that the media sheet can show. */
data class PageMediaInfo(
    val items: List<DetectedMedia> = emptyList(),
    val pageTitle: String = "",
    val posterUrl: String? = null,
)

/**
 * Owns the one WebView, applies protection to its traffic and reports what the page contains.
 * The view survives tab switches; the Compose screen just attaches and detaches it.
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserController(
    context: Context,
    private val protection: ProtectionManager,
    private val mediaDetectionEnabled: () -> Boolean = { true },
) {
    /** Set by the UI. Called on the main thread. */
    var onMagnet: (String) -> Unit = {}
    var onDownloadRequest: (String) -> Unit = {}

    val webView: WebView = WebView(context)

    private val _page = MutableStateFlow(PageInfo())
    val page: StateFlow<PageInfo> = _page.asStateFlow()

    private val _media = MutableStateFlow(PageMediaInfo())
    val media: StateFlow<PageMediaInfo> = _media.asStateFlow()

    private val _customView = MutableStateFlow<View?>(null)
    val customView: StateFlow<View?> = _customView.asStateFlow()
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    @Volatile private var pageHost: String? = null
    private val sniffed = LinkedHashMap<String, MediaKind>()
    private var domItems: List<DetectedMedia> = emptyList()
    private var domTitle = ""
    private var domPoster: String? = null
    private var scanToken = 0

    init {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        webView.setDownloadListener { url, _, _, _, _ -> onDownloadRequest(url) }
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
    }

    // ---- Navigation ----

    /** Opens what the user typed: a link, a host name or search words. Magnet links go to the torrent flow instead. */
    fun open(input: String) {
        val target = BrowserInput.resolve(input) ?: return
        if (target.startsWith("magnet:", ignoreCase = true)) {
            onMagnet(target)
            return
        }
        _page.value = _page.value.copy(url = target, error = null, loading = true, progress = 0)
        webView.loadUrl(target)
    }

    fun goBack() {
        if (webView.canGoBack()) webView.goBack() else goHome()
    }

    fun goForward() {
        if (webView.canGoForward()) webView.goForward()
    }

    fun reload() {
        _page.value = _page.value.copy(error = null)
        webView.reload()
    }

    fun stop() {
        webView.stopLoading()
        _page.value = _page.value.copy(loading = false)
    }

    fun goHome() {
        webView.stopLoading()
        _page.value = _page.value.copy(url = "", title = "", loading = false, progress = 0, error = null)
        clearMedia()
    }

    fun retry() {
        val url = _page.value.error?.failingUrl ?: _page.value.url
        if (url.isNotEmpty()) open(url)
    }

    fun onPause() = webView.onPause()
    fun onResume() = webView.onResume()

    fun destroy() {
        hideCustomView()
        webView.stopLoading()
        webView.destroy()
    }

    /** Removes cookies, cache, history and site storage, then returns to the home page. */
    fun clearBrowsingData() {
        webView.stopLoading()
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        goHome()
    }

    fun hideCustomView() {
        if (_customView.value != null) {
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            _customView.value = null
        }
    }

    // ---- Media detection ----

    private fun clearMedia() {
        synchronized(sniffed) { sniffed.clear() }
        domItems = emptyList()
        domTitle = ""
        domPoster = null
        scanToken++
        publishMedia()
    }

    private fun publishMedia() {
        if (!mediaDetectionEnabled()) {
            _media.value = PageMediaInfo()
            return
        }
        val items = LinkedHashMap<String, DetectedMedia>()
        synchronized(sniffed) { sniffed.forEach { (u, k) -> items[u] = DetectedMedia(u, k) } }
        domItems.forEach { items.putIfAbsent(it.url, it) }
        _media.value = PageMediaInfo(items.values.take(MAX_MEDIA).toList(), domTitle.ifBlank { _page.value.title }, domPoster)
    }

    private fun scanPage() {
        val token = scanToken
        webView.evaluateJavascript(SCAN_SCRIPT) { raw ->
            if (token != scanToken || raw.isNullOrEmpty() || raw == "null") return@evaluateJavascript
            runCatching {
                val json = JSONObject(JSONTokener(raw).nextValue() as String)
                val found = ArrayList<DetectedMedia>()
                val arr = json.getJSONArray("m")
                for (i in 0 until arr.length()) {
                    val url = arr.getString(i)
                    if (url.startsWith("http", ignoreCase = true)) {
                        val kind = MediaSniffer.kindOfUrl(url) ?: MediaKind.VIDEO
                        found += DetectedMedia(url, kind)
                    }
                }
                domItems = found
                domTitle = json.optString("title")
                domPoster = json.optString("img").takeIf { it.startsWith("http", ignoreCase = true) }
                publishMedia()
            }
        }
    }

    private fun scheduleScans() {
        scanPage()
        webView.postDelayed({ scanPage() }, 1500)
        webView.postDelayed({ scanPage() }, 4500)
    }

    // ---- Web clients ----

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val uri = request.url
            val scheme = uri.scheme
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host ?: return null
            if (request.isForMainFrame) {
                pageHost = host
                return null
            }
            val blocked = protection.classify(host, pageHost)
            if (blocked != null) {
                protection.recordBlocked(blocked)
                return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            val kind = MediaSniffer.kindOfUrl(uri.toString())
            if (kind != null) {
                val added = synchronized(sniffed) {
                    if (sniffed.size < MAX_MEDIA && !sniffed.containsKey(uri.toString())) {
                        sniffed[uri.toString()] = kind
                        true
                    } else false
                }
                if (added) publishMedia()
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            return when (uri.scheme?.lowercase()) {
                "http", "https" -> false
                "magnet" -> {
                    onMagnet(uri.toString())
                    true
                }
                "mailto", "tel" -> {
                    if (request.hasGesture()) {
                        runCatching {
                            view.context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    true
                }
                // Other app schemes (intent:, market:) are not opened silently from a page.
                else -> true
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            pageHost = BrowserInput.hostOf(url)
            clearMedia()
            _page.value = _page.value.copy(
                url = url, loading = true, progress = 0, error = null,
                canGoBack = view.canGoBack(), canGoForward = view.canGoForward(),
            )
        }

        override fun onPageFinished(view: WebView, url: String) {
            _page.value = _page.value.copy(
                url = if (url == "about:blank") _page.value.url else url,
                title = view.title.orEmpty(), loading = false, progress = 100,
                canGoBack = view.canGoBack(), canGoForward = view.canGoForward(),
            )
            protection.flush()
            scheduleScans()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            _page.value = _page.value.copy(url = url, canGoBack = view.canGoBack(), canGoForward = view.canGoForward())
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                _page.value = _page.value.copy(error = PageError(error.errorCode, request.url.toString()), loading = false)
            }
        }

        @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.O)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            _page.value = _page.value.copy(error = PageError(-1, _page.value.url), loading = false)
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            _page.value = _page.value.copy(progress = newProgress, loading = newProgress < 100)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            _page.value = _page.value.copy(title = title.orEmpty())
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture && protection.shouldBlockPopups(pageHost)) {
                protection.recordPopup()
                protection.flush()
                return false
            }
            // A popup the user asked for opens in this same tab instead of a hidden window.
            val temp = WebView(view.context)
            temp.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val target = request.url.toString()
                    v.post { v.destroy() }
                    if (target.startsWith("http", ignoreCase = true)) webView.post { open(target) }
                    return true
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = temp
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            customViewCallback?.onCustomViewHidden()
            customViewCallback = callback
            _customView.value = view
        }

        override fun onHideCustomView() {
            customViewCallback = null
            _customView.value = null
        }
    }

    companion object {
        private const val MAX_MEDIA = 12

        private val SCAN_SCRIPT = """
            (function(){
              var out=[];
              function add(u){ if(u && /^https?:/i.test(u) && out.indexOf(u)<0) out.push(u); }
              document.querySelectorAll('video,audio').forEach(function(m){
                add(m.currentSrc||m.src);
                m.querySelectorAll('source').forEach(function(s){ add(s.src); });
              });
              var og=document.querySelector('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"]');
              if(og) add(og.content);
              var img=document.querySelector('meta[property="og:image"]');
              return JSON.stringify({m:out,title:document.title||'',img:img?img.content:''});
            })()
        """.trimIndent()
    }
}
