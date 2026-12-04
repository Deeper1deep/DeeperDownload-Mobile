package com.deeper.download.browser

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import androidx.webkit.ProfileStore
import java.util.UUID

/**
 * One private browsing session: a temporary WebView profile shared by every private tab that is open at the
 * same time. The profile has its own cookies, cache, local/session storage, IndexedDB and service workers, so
 * nothing is shared with the normal profile. Needs `WebViewFeature.MULTI_PROFILE`; callers check that first
 * and never open a private tab without it.
 *
 * Main thread only, except [cookieHeaderFor], which may be called from any thread.
 */
class PrivateSession {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var name: String? = null

    @Volatile
    private var cookies: CookieManager? = null

    val active: Boolean get() = name != null

    /** The profile name for the running session, creating the profile on first use. */
    fun profileName(): String {
        name?.let { return it }
        val created = PREFIX + UUID.randomUUID().toString()
        val profile = ProfileStore.getInstance().getOrCreateProfile(created)
        // Kept so background threads never have to touch the profile store.
        cookies = profile.cookieManager
        name = created
        return created
    }

    /** The cookie manager of the private profile, or null when no session is running. */
    fun cookieManager(): CookieManager? = cookies

    /**
     * Cookies to send for [url] from the private profile only. Null when there is no session or no cookie.
     * Never falls back to the normal profile.
     */
    fun cookieHeaderFor(url: String): String? =
        runCatching { cookies?.getCookie(url) }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * Ends the session. Every WebView that used the profile must already be destroyed. The profile is then
     * deleted; Android may finish removing the files later, and a profile that is still in use is retried a few
     * times. No claim is made that the data is securely overwritten.
     */
    fun end() {
        val ended = name ?: return
        name = null
        cookies = null
        tryDelete(ended, attemptsLeft = 6)
    }

    private fun tryDelete(profile: String, attemptsLeft: Int) {
        val done = try {
            ProfileStore.getInstance().deleteProfile(profile)
            true
        } catch (e: IllegalStateException) {
            false // a WebView of that profile is still being torn down
        } catch (e: Exception) {
            true // not supported or already gone: nothing more to do
        }
        if (!done && attemptsLeft > 0) main.postDelayed({ tryDelete(profile, attemptsLeft - 1) }, 400)
    }

    companion object {
        const val PREFIX = "private-"

        /** Deletes private profiles left by a previous run (for example after a crash), so no old session is restored. */
        fun sweepLeftovers() {
            runCatching {
                val store = ProfileStore.getInstance()
                store.allProfileNames.filter { it.startsWith(PREFIX) }.forEach { runCatching { store.deleteProfile(it) } }
            }
        }
    }
}
