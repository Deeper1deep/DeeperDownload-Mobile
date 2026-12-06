package com.deeper.download.browser

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView

/**
 * What the privacy screens clear. These act on the normal browsing profile; private tabs keep their data in
 * a temporary profile that is deleted when the private session ends.
 */
object SiteData {
    fun clearCookies() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
    }

    fun clearCache(webView: WebView?) {
        runCatching { webView?.clearCache(true) }
    }

    /** Local storage, IndexedDB, web SQL and application caches that sites keep. Cookies are separate. */
    fun clearSiteData() {
        WebStorage.getInstance().deleteAllData()
    }
}
