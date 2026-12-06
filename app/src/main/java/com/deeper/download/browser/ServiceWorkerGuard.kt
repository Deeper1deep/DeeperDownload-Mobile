package com.deeper.download.browser

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.ProfileStore
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import com.deeper.download.platform.WebEngine
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Applies the same blocking policy to requests made by service workers. A service worker's own fetches never
 * reach a tab's request callback, so without this an ad or tracker script could load from a worker.
 *
 * Limit: the WebView tells us nothing about which page a worker serves. The page address used for site
 * exceptions and first/third-party rules is taken from the request's `Origin` or `Referer` header; when
 * neither is there, the page is unknown, so rules that only apply to third-party requests do not match and
 * nothing is blocked on a guess. Needs `SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST`; where the provider does not
 * offer it, workers are not covered and the dashboard says so.
 *
 * Each WebView profile has its own worker controller, so a private session gets its own client and shares no
 * state with the normal profile.
 */
object ServiceWorkerGuard {
    private val installed = ConcurrentHashMap.newKeySet<String>()

    /** True when the provider can hand service-worker requests to the app at all. */
    fun available(): Boolean =
        WebEngine.supported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)

    /** Pure decision, kept apart from the WebView classes so it can be unit tested. */
    internal fun decide(protection: ProtectionManager, url: String, origin: String?, referer: String?, type: ResourceType): BlockKind? {
        val pageHost = hostOfHeader(origin) ?: hostOfHeader(referer)
        return protection.decide(url, pageHost, type, fromServiceWorker = true)
    }

    internal fun hostOfHeader(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return UrlInput.hostOf(value.trim().lowercase())
    }

    @android.annotation.SuppressLint("RequiresFeature")
    /** Installs the client for [profileName] (null: the normal profile). Safe to call again; the main thread only. */
    fun install(protection: ProtectionManager, profileName: String?): Boolean {
        if (!available()) return false
        val key = profileName ?: ""
        if (!installed.add(key)) return true
        val ok = runCatching {
            if (profileName == null) {
                ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                        blockedResponse(protection, request)
                })
            } else {
                if (!WebEngine.supportsPrivateProfiles()) return@runCatching false
                val profile = ProfileStore.getInstance().getProfile(profileName) ?: return@runCatching false
                profile.serviceWorkerController.setServiceWorkerClient(object : android.webkit.ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                        blockedResponse(protection, request)
                })
            }
            true
        }.getOrDefault(false)
        if (!ok) installed.remove(key)
        return ok
    }

    /** Shared decision for both controllers: null lets the request through, otherwise an empty 200. */
    private fun blockedResponse(protection: ProtectionManager, request: WebResourceRequest): WebResourceResponse? {
        val headers = request.requestHeaders.orEmpty()
        if (decide(
            protection,
            request.url.toString(),
            headers["Origin"] ?: headers["origin"],
            headers["Referer"] ?: headers["referer"],
            typeOf(request.url, headers["Accept"] ?: headers["accept"]),
        ) == null) return null
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    /** Forget a private profile once its session ended, so a later one with the same name is set up again. */
    fun forget(profileName: String?) {
        installed.remove(profileName ?: "")
    }

    internal fun typeOf(uri: Uri, accept: String?): ResourceType = resourceTypeOf(uri.path.orEmpty(), accept)
}

/** Guesses a request's type from its path and Accept header; shared by tab and service-worker requests. */
internal fun resourceTypeOf(path: String, accept: String?): ResourceType {
    val p = path.lowercase()
    return when (p.substringAfterLast('.', "")) {
        "js", "mjs" -> ResourceType.SCRIPT
        "css" -> ResourceType.STYLESHEET
        "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp" -> ResourceType.IMAGE
        "woff", "woff2", "ttf", "otf" -> ResourceType.FONT
        "mp4", "m4v", "webm", "mkv", "mov", "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac" -> ResourceType.MEDIA
        else -> {
            val a = accept.orEmpty()
            when {
                a.startsWith("image/") -> ResourceType.IMAGE
                a.startsWith("text/css") -> ResourceType.STYLESHEET
                else -> ResourceType.OTHER
            }
        }
    }
}
