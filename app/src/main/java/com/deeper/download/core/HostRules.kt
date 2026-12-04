package com.deeper.download.core

/** Pure host-name helpers behind ad/tracker blocking and the allowed-sites list. */
object HostRules {
    private val HOSTNAME = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

    fun normalize(host: String): String = host.trim().lowercase().trimEnd('.').removePrefix("www.")

    /** True when [host] or any parent domain (never a bare top-level name) is in [set]. */
    fun matches(host: String, set: Set<String>): Boolean {
        var h = normalize(host)
        while (h.contains('.')) {
            if (h in set) return true
            h = h.substringAfter('.')
        }
        return false
    }

    /** True when the two hosts are the same site or one is a subdomain of the other (first-party traffic is never blocked). */
    fun sameSite(a: String, b: String?): Boolean {
        if (b == null) return false
        val x = normalize(a)
        val y = normalize(b)
        return x == y || x.endsWith(".$y") || y.endsWith(".$x")
    }

    fun isValidHostname(value: String): Boolean = value.length <= 253 && HOSTNAME.matches(value)

    /**
     * Reads a block list in either "one domain per line" or hosts-file format.
     * Comments, local names and anything that is not a valid host name are skipped. Stops at [limit] entries.
     */
    fun parseList(text: String, limit: Int = 300_000): Set<String> {
        val out = HashSet<String>()
        for (raw in text.lineSequence()) {
            if (out.size >= limit) break
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("!")) continue
            val parts = line.split(Regex("\\s+"))
            val candidate = when {
                parts.size == 1 -> parts[0]
                parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1") -> parts[1]
                else -> continue
            }
            val host = normalize(candidate)
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) continue
            if (isValidHostname(host)) out += host
        }
        return out
    }
}
