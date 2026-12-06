package com.deeper.download.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * What a page can ask the browser for: files, camera, microphone, location.
 * One per tab. Nothing is granted unless the user said yes (now, or earlier and remembered),
 * and Android's own permission prompt is always shown when the app does not hold the permission yet.
 * A private tab (profileName != null) never remembers anything.
 */
class PageInteractions(private val context: Context, private val isPrivate: Boolean) {
    private val store get() = SitePermissionStore.get(context)

    /** The question the screen shows, or null. */
    var prompt by mutableStateOf<SitePermissionPrompt?>(null)
        private set
    private val queue = ArrayDeque<SitePermissionPrompt>()
    private val cancelHooks = HashMap<Any, () -> Unit>()

    private var fileCallback: ValueCallback<Array<Uri>>? = null

    // ---- Camera / microphone ----

    fun onPermissionRequest(request: PermissionRequest) {
        val host = request.origin?.host.orEmpty()
        val resources = SitePermissionPolicy.supportedIn(request.resources)
        if (host.isEmpty() || resources.isEmpty()) {
            request.deny()
            return
        }
        var dead = false
        cancelHooks[request] = { dead = true }
        ask(host, resources, { dead }) { granted ->
            cancelHooks.remove(request)
            val web = granted.mapNotNull { SitePermissionPolicy.webResourceOf(it) }
            if (web.isEmpty()) request.deny() else request.grant(web.toTypedArray())
        }
    }

    fun onPermissionRequestCanceled(request: PermissionRequest) {
        cancelHooks.remove(request)?.invoke()
        dropDead()
    }

    // ---- Location ----

    fun onGeolocationPrompt(origin: String?, callback: GeolocationPermissions.Callback) {
        val host = runCatching { Uri.parse(origin).host }.getOrNull().orEmpty()
        if (host.isEmpty()) {
            callback.invoke(origin, false, false)
            return
        }
        val key = Any()
        var dead = false
        cancelHooks[key] = { dead = true }
        geoKey = key
        ask(host, listOf(SiteResource.LOCATION), { dead }) { granted ->
            cancelHooks.remove(key)
            callback.invoke(origin, SiteResource.LOCATION in granted, false)
        }
    }

    private var geoKey: Any? = null

    fun onGeolocationHide() {
        geoKey?.let { cancelHooks.remove(it)?.invoke() }
        geoKey = null
        dropDead()
    }

    // ---- The shared decision path ----

    private fun ask(host: String, resources: List<SiteResource>, isDead: () -> Boolean, finish: (List<SiteResource>) -> Unit) {
        val remembered = if (isPrivate) null else SitePermissionPolicy.remembered(store, host, resources)
        when (remembered) {
            SiteDecision.DENY -> finish(emptyList())
            SiteDecision.ALLOW -> useAndroid(resources, finish)
            null -> {
                var answered = false
                val p = SitePermissionPrompt(host, resources, canRemember = !isPrivate) { allow, remember ->
                    if (answered || isDead()) return@SitePermissionPrompt
                    answered = true
                    if (remember && !isPrivate) {
                        val d = if (allow) SiteDecision.ALLOW else SiteDecision.DENY
                        resources.forEach { store.set(host, it, d) }
                    }
                    next()
                    if (allow) useAndroid(resources, finish) else finish(emptyList())
                }
                deadChecks[p] = isDead
                queue.addLast(p)
                pump()
            }
        }
    }

    private val deadChecks = HashMap<SitePermissionPrompt, () -> Boolean>()

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** The user said yes. Android still has the last word: a missing runtime permission is asked for, never skipped. */
    private fun useAndroid(resources: List<SiteResource>, finish: (List<SiteResource>) -> Unit) {
        val missing = SitePermissionPolicy.missingAndroidPermissions(resources, ::granted)
        if (missing.isEmpty()) {
            finish(resources)
            return
        }
        val launched = BrowserHostBridge.askAndroidPermissions(missing.toTypedArray()) {
            finish(SitePermissionPolicy.usableAfterPrompt(resources, ::granted))
        }
        if (!launched) finish(emptyList())
    }

    private fun pump() {
        if (prompt == null) {
            val n = queue.removeFirstOrNull() ?: return
            prompt = n
        }
    }

    private fun next() {
        prompt = null
        pump()
    }

    /** Removes questions whose request the WebView has cancelled (page left, frame gone). */
    private fun dropDead() {
        queue.removeAll { deadChecks[it]?.invoke() == true }
        val cur = prompt
        if (cur != null && deadChecks[cur]?.invoke() == true) {
            prompt = null
            pump()
        }
        deadChecks.keys.retainAll(queue.toSet() + listOfNotNull(prompt))
    }

    // ---- File chooser ----

    /** `<input type=file>`. Returns true when the picker was opened; the callback is always answered exactly once. */
    fun onShowFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams?): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            val mimes = FileChooserSpec.mimeTypes(params?.acceptTypes)
            when {
                mimes.isEmpty() -> type = "*/*"
                mimes.size == 1 -> type = mimes[0]
                else -> {
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
                }
            }
            if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val opened = BrowserHostBridge.pickFile(intent) { code, data ->
            val cb = fileCallback
            fileCallback = null
            val uris = if (code == Activity.RESULT_OK) WebChromeClient.FileChooserParams.parseResult(code, data) else null
            cb?.onReceiveValue(uris)
        }
        if (!opened) {
            fileCallback = null
            callback.onReceiveValue(null)
        }
        return true
    }

    /** The tab is closing: nothing may wait on it any more. */
    fun release() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        cancelHooks.values.forEach { it() }
        cancelHooks.clear()
        queue.forEach { it.respond(false, false) }
        queue.clear()
        prompt = null
    }
}
