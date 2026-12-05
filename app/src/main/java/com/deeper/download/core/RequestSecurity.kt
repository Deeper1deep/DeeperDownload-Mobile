package com.deeper.download.core

import java.net.URI

/**
 * The rules that decide where cookies and credentials may be sent, and which redirects a download
 * may follow. Pure Kotlin; the HTTP client applies them (see `Http.guardRedirects`).
 *
 * - Cookies and credentials only ever travel over HTTPS, never over plain HTTP.
 * - They are never forwarded to a different host after a redirect.
 * - A redirect may not downgrade HTTPS to HTTP, leave http(s), or lead from a public host to a
 *   loopback / private-network address (a way to make the app talk to devices on the user's network).
 */
object RequestSecurity {

    /** Headers that carry a login. Removed from any request that must not carry credentials. */
    val CREDENTIAL_HEADERS: List<String> = listOf("Authorization", "Proxy-Authorization", "Cookie")

    enum class RedirectVerdict { ALLOW, DOWNGRADE, UNSUPPORTED_SCHEME, LOCAL_TARGET }

    fun isHttps(url: String): Boolean = schemeOf(url) == "https"

    /** Cookies and credentials may be attached to this address. */
    fun mayCarryCredentials(url: String): Boolean = isHttps(url)

    fun hostOf(url: String): String? =
        runCatching { URI(url.trim()).host }.getOrNull()?.removeSurrounding("[", "]")?.lowercase()?.ifEmpty { null }

    fun sameHost(a: String, b: String): Boolean {
        val hostA = hostOf(a) ?: return false
        return hostA == hostOf(b)
    }

    /** Whether following a redirect from [from] to the absolute address [to] is allowed. */
    fun checkRedirect(from: String, to: String): RedirectVerdict {
        val target = schemeOf(to)
        if (target != "http" && target != "https") return RedirectVerdict.UNSUPPORTED_SCHEME
        if (hostOf(to) == null) return RedirectVerdict.UNSUPPORTED_SCHEME
        if (schemeOf(from) == "https" && target == "http") return RedirectVerdict.DOWNGRADE
        val toHost = hostOf(to)!!
        val fromHost = hostOf(from)
        if (isLocalHost(toHost) && (fromHost == null || !isLocalHost(fromHost))) return RedirectVerdict.LOCAL_TARGET
        return RedirectVerdict.ALLOW
    }

    /**
     * True for "localhost", loopback, link-local and private-network address literals. Names are not
     * resolved (no DNS here), so only literals and "localhost" can match.
     */
    fun isLocalHost(host: String): Boolean {
        val h = host.removeSurrounding("[", "]").lowercase().trimEnd('.')
        if (h == "localhost" || h.endsWith(".localhost")) return true
        parseIpv4(h)?.let { return isLocalIpv4(it) }
        if (!h.contains(':')) return false
        if (h == "::" || h == "::1") return true
        val mapped = h.removePrefix("::ffff:")
        if (mapped != h) parseIpv4(mapped)?.let { return isLocalIpv4(it) }
        val first = h.substringBefore(':').toIntOrNull(16) ?: return false
        return first in 0xfc00..0xfdff || (first and 0xffc0) == 0xfe80
    }

    private fun parseIpv4(h: String): IntArray? {
        val parts = h.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val n = parts[i].toIntOrNull() ?: return null
            if (n !in 0..255 || parts[i].length > 3) return null
            out[i] = n
        }
        return out
    }

    private fun isLocalIpv4(o: IntArray): Boolean = when {
        o[0] == 0 || o[0] == 127 || o[0] == 10 -> true
        o[0] == 169 && o[1] == 254 -> true
        o[0] == 172 && o[1] in 16..31 -> true
        o[0] == 192 && o[1] == 168 -> true
        o[0] == 100 && o[1] in 64..127 -> true
        else -> false
    }

    private fun schemeOf(url: String): String? =
        runCatching { URI(url.trim()).scheme }.getOrNull()?.lowercase()
}
