package com.deeper.download.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.deeper.download.core.siteHost
import java.io.File
import java.util.concurrent.Executors

/**
 * Site icons the WebView itself received while browsing, one small PNG per host. Nothing is fetched
 * for this, and private tabs never write here.
 */
object FaviconStore {
    private val memory = HashMap<String, Bitmap>()
    private val io = Executors.newSingleThreadExecutor()

    /** Bumped when an icon changes, so visible tiles redraw. */
    var version by mutableIntStateOf(0)
        private set

    private fun dir(context: Context) = File(context.cacheDir, "favicons")

    private fun fileFor(context: Context, host: String) =
        File(dir(context), host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")

    @Synchronized
    fun get(context: Context, url: String): Bitmap? {
        val host = siteHost(url) ?: return null
        memory[host]?.let { return it }
        val file = fileFor(context, host)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.path)?.also { memory[host] = it }
    }

    fun put(context: Context, url: String, icon: Bitmap) {
        val host = siteHost(url) ?: return
        synchronized(this) { memory[host] = icon }
        version++
        val app = context.applicationContext
        io.execute {
            runCatching {
                dir(app).mkdirs()
                fileFor(app, host).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** Part of "clear browsing data": icons show which sites were visited. */
    fun clear(context: Context) {
        synchronized(this) { memory.clear() }
        dir(context).deleteRecursively()
        version++
    }
}
