package com.deeper.download.platform

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.webkit.WebSettings
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.deeper.download.core.WebEngineStatus
import com.deeper.download.core.chromiumMajorOf
import com.deeper.download.core.classifyWebEngine

/** What the active WebView provider offers. Everything here is read from the device at run time. */
data class WebEngineInfo(
    /** The provider's package, or null when no provider could be found. */
    val providerPackage: String?,
    val providerLabel: String?,
    val versionName: String?,
    val versionCode: Long?,
    val androidApi: Int,
    val userAgent: String?,
    /** The Chromium major version, only when the user agent states one. */
    val chromiumMajor: Int?,
    val safeBrowsing: Boolean,
    val multiProfile: Boolean,
    val rendererMonitoring: Boolean,
    val webMessageListener: Boolean,
    val serviceWorkers: Boolean,
    val serviceWorkerInterception: Boolean,
    val status: WebEngineStatus,
) {
    /** Names of the features the browser's privacy and stability behaviour depends on that are missing. */
    val missingRequired: List<String>
        get() = buildList {
            if (!multiProfile) add("MULTI_PROFILE")
            if (!rendererMonitoring) add("WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE")
        }
}

object WebEngine {
    /** Reads the provider and its features. Safe to call with no provider installed. */
    fun detect(context: Context): WebEngineInfo {
        val pkg: PackageInfo? = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
        val label = pkg?.applicationInfo?.let { runCatching { context.packageManager.getApplicationLabel(it).toString() }.getOrNull() }
        val code = pkg?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
        }
        // The default user agent is read without creating a WebView; null when the provider is unusable.
        val ua = if (pkg != null) runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull() else null
        val multi = supported(WebViewFeature.MULTI_PROFILE)
        val renderer = supported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)
        val info = WebEngineInfo(
            providerPackage = pkg?.packageName,
            providerLabel = label,
            versionName = pkg?.versionName,
            versionCode = code,
            androidApi = Build.VERSION.SDK_INT,
            userAgent = ua,
            chromiumMajor = chromiumMajorOf(ua),
            safeBrowsing = supported(WebViewFeature.SAFE_BROWSING_ENABLE),
            multiProfile = multi,
            rendererMonitoring = renderer,
            webMessageListener = supported(WebViewFeature.WEB_MESSAGE_LISTENER),
            serviceWorkers = supported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE),
            serviceWorkerInterception = supported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST),
            status = WebEngineStatus.UNAVAILABLE,
        )
        return info.copy(status = classifyWebEngine(pkg != null, info.missingRequired))
    }

    fun supported(feature: String): Boolean = runCatching { WebViewFeature.isFeatureSupported(feature) }.getOrDefault(false)

    /** True when private tabs can have their own isolated storage on this device. */
    fun supportsPrivateProfiles(): Boolean = supported(WebViewFeature.MULTI_PROFILE)

    /** The provider's market page, only for providers known to be updatable through Google Play. */
    fun updatePageFor(packageName: String?): String? = when (packageName) {
        "com.google.android.webview" -> "market://details?id=com.google.android.webview"
        "com.android.chrome" -> "market://details?id=com.android.chrome"
        else -> null
    }
}
