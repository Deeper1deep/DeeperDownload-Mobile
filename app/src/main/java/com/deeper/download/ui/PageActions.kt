package com.deeper.download.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.deeper.download.OpenPageActivity
import com.deeper.download.R
import com.deeper.download.browser.FaviconStore
import com.deeper.download.core.siteHost

/** Asks the launcher to pin a shortcut to [url]. False when this launcher cannot. */
fun pinPageToHomeScreen(context: Context, url: String, title: String): Boolean {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
    val label = title.ifBlank { siteHost(url) ?: url }
    val icon = FaviconStore.get(context, url)?.let { IconCompat.createWithBitmap(it) }
        ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher)
    val info = ShortcutInfoCompat.Builder(context, "page-" + url.hashCode())
        .setShortLabel(label.take(30))
        .setLongLabel(label.take(80))
        .setIcon(icon)
        .setIntent(Intent(context, OpenPageActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)))
        .build()
    return runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)
}
