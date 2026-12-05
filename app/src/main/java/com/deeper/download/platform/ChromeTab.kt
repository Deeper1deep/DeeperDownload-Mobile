package com.deeper.download.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent

private const val CHROME_PACKAGE = "com.android.chrome"

/**
 * Opens [url] in a Chrome Custom Tab, for pages the app could not read itself. Without Chrome the
 * default browser opens it. Returns false only when nothing on the phone can open web links.
 */
fun openInChrome(context: Context, url: String): Boolean {
    val uri = Uri.parse(url)
    if (uri.scheme != "http" && uri.scheme != "https") return false
    val chromeInstalled = runCatching {
        context.packageManager.getPackageInfo(CHROME_PACKAGE, 0)
        true
    }.getOrDefault(false)
    return try {
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        if (chromeInstalled) tab.intent.setPackage(CHROME_PACKAGE)
        tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(context, uri)
        true
    } catch (e: Exception) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e2: Exception) {
            false
        }
    }
}

