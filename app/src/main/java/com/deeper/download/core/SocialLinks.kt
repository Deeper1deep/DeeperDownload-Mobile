package com.deeper.download.core

import java.net.URI

/**
 * Recognises Facebook page addresses (facebook.com and its subdomains,
 * fb.com, fb.watch). Facebook gives a video address only to a signed-in
 * browser, so the link analyser cannot read these pages and sends the user
 * to the in-app browser instead. Pure, so it is tested without a phone.
 */
object SocialLinks {

    private val FACEBOOK_DOMAINS = listOf("facebook.com", "fb.com", "fb.watch")

    /** True when [rawUrl] is an http(s) address on a Facebook host. */
    fun isFacebookUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        return FACEBOOK_DOMAINS.any { host == it || host.endsWith(".$it") }
    }
}
