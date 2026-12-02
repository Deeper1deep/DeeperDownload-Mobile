package com.deeper.download.browser

enum class ResourceType { DOCUMENT, SCRIPT, IMAGE, STYLESHEET, MEDIA, FONT, OTHER }

/** What a blocked request was: an advertisement or a tracker (decided by the list it came from). */
enum class BlockKind { AD, TRACKER }

internal object Domains {
    private val SECOND_LEVEL = setOf(
        "co.uk", "org.uk", "gov.uk", "ac.uk", "com.au", "net.au", "org.au", "co.jp", "com.br", "co.in",
        "com.eg", "com.tr", "co.za", "com.mx", "com.ar", "co.nz", "com.sa", "com.cn", "com.hk", "com.sg",
    )

    /** Rough "registrable domain": good enough to tell first-party from third-party requests. */
    fun base(host: String): String {
        val labels = host.split('.')
        if (labels.size <= 2 || labels.all { it.all(Char::isDigit) }) return host
        val last2 = labels.takeLast(2).joinToString(".")
        return if (last2 in SECOND_LEVEL) labels.takeLast(3).joinToString(".") else last2
    }

    fun isSameOrSub(host: String, domain: String) = host == domain || host.endsWith(".$domain")
}

internal class Rule(
    val pattern: String,
    val hostAnchored: Boolean,
    val startAnchored: Boolean,
    val endAnchored: Boolean,
    val kind: BlockKind,
    val types: Set<ResourceType>?,
    val notTypes: Set<ResourceType>,
    /** true: third-party requests only; false: first-party only; null: both. */
    val thirdParty: Boolean?,
    val domainsInclude: List<String>,
    val domainsExclude: List<String>,
) {
    fun matches(url: String, host: String, pageHost: String?, type: ResourceType): Boolean {
        if (types != null && type !in types) return false
        if (type in notTypes) return false
        if (thirdParty != null) {
            val third = pageHost != null && Domains.base(host) != Domains.base(pageHost)
            if (thirdParty != third) return false
        }
        if (domainsInclude.isNotEmpty() && (pageHost == null || domainsInclude.none { Domains.isSameOrSub(pageHost, it) })) return false
        if (domainsExclude.isNotEmpty() && pageHost != null && domainsExclude.any { Domains.isSameOrSub(pageHost, it) }) return false
        return matchesUrl(url)
    }

    private fun matchesUrl(url: String): Boolean {
        if (hostAnchored) {
            val authorityStart = url.indexOf("://").let { if (it >= 0) it + 3 else 0 }
            var authorityEnd = url.length
            for (i in authorityStart until url.length) {
                val ch = url[i]
                if (ch == '/' || ch == '?' || ch == '#') { authorityEnd = i; break }
            }
            if (matchHere(pattern, 0, url, authorityStart, endAnchored)) return true
            for (i in authorityStart until authorityEnd) {
                if (url[i] == '.' && matchHere(pattern, 0, url, i + 1, endAnchored)) return true
            }
            return false
        }
        if (startAnchored) return matchHere(pattern, 0, url, 0, endAnchored)
        for (start in 0..url.length) {
            if (matchHere(pattern, 0, url, start, endAnchored)) return true
        }
        return false
    }

    companion object {
        private fun isSeparator(c: Char) = !(c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '%')

        /** Matches [p] (with `*` wildcards and `^` separators) against [s] starting at [si]. */
        fun matchHere(p: String, pi: Int, s: String, si: Int, endAnchor: Boolean): Boolean {
            var i = pi
            var j = si
            while (i < p.length) {
                when (val ch = p[i]) {
                    '*' -> {
                        while (i < p.length && p[i] == '*') i++
                        if (i == p.length) return true
                        for (k in j..s.length) {
                            if (matchHere(p, i, s, k, endAnchor)) return true
                        }
                        return false
                    }
                    '^' -> {
                        if (j == s.length) {
                            i++
                        } else {
                            if (!isSeparator(s[j])) return false
                            i++
                            j++
                        }
                    }
                    else -> {
                        if (j >= s.length || s[j] != ch) return false
                        i++
                        j++
                    }
                }
            }
            return !endAnchor || j == s.length
        }
    }
}

internal data class ParsedRule(val rule: Rule, val exception: Boolean)

internal object RuleParser {
    private val TYPE_NAMES = mapOf(
        "script" to ResourceType.SCRIPT,
        "image" to ResourceType.IMAGE,
        "stylesheet" to ResourceType.STYLESHEET,
        "media" to ResourceType.MEDIA,
        "font" to ResourceType.FONT,
        "subdocument" to ResourceType.OTHER,
        "xmlhttprequest" to ResourceType.OTHER,
        "object" to ResourceType.OTHER,
        "ping" to ResourceType.OTHER,
        "websocket" to ResourceType.OTHER,
        "other" to ResourceType.OTHER,
    )

    /** Returns null for comments, cosmetic rules and anything this engine does not understand (those are skipped, never guessed). */
    fun parse(line: String, kind: BlockKind): ParsedRule? {
        var s = line.trim()
        if (s.isEmpty() || s[0] == '!' || s[0] == '[') return null
        if (s.contains("##") || s.contains("#@#") || s.contains("#?#") || s.contains("#$#") || s.contains("#%#")) return null
        var exception = false
        if (s.startsWith("@@")) {
            exception = true
            s = s.substring(2)
        }
        var options: String? = null
        val dollar = s.lastIndexOf('$')
        if (dollar >= 0) {
            options = s.substring(dollar + 1)
            s = s.substring(0, dollar)
        }
        if (s.length > 2 && s.startsWith("/") && s.endsWith("/")) return null // regular-expression rule

        var types: MutableSet<ResourceType>? = null
        val notTypes = HashSet<ResourceType>()
        var third: Boolean? = null
        val include = ArrayList<String>()
        val exclude = ArrayList<String>()
        if (options != null) {
            for (raw in options.split(',')) {
                val opt = raw.trim().lowercase()
                if (opt.isEmpty()) continue
                when {
                    opt == "third-party" || opt == "3p" -> third = true
                    opt == "~third-party" || opt == "1p" || opt == "first-party" -> third = false
                    opt == "important" -> Unit
                    opt.startsWith("domain=") -> {
                        for (d in opt.removePrefix("domain=").split('|')) {
                            if (d.isEmpty()) continue
                            if (d.startsWith("~")) exclude += d.substring(1) else include += d
                        }
                    }
                    opt.startsWith("~") && TYPE_NAMES.containsKey(opt.substring(1)) -> notTypes += TYPE_NAMES.getValue(opt.substring(1))
                    TYPE_NAMES.containsKey(opt) -> {
                        if (types == null) types = HashSet()
                        types.add(TYPE_NAMES.getValue(opt))
                    }
                    else -> return null
                }
            }
        }

        var p = s.lowercase()
        var hostAnchored = false
        var startAnchored = false
        var endAnchored = false
        if (p.startsWith("||")) {
            hostAnchored = true
            p = p.substring(2)
        } else if (p.startsWith("|")) {
            startAnchored = true
            p = p.substring(1)
        }
        if (p.endsWith("|")) {
            endAnchored = true
            p = p.dropLast(1)
        }
        if (p.isEmpty() || p == "*" || p == "^") return null
        return ParsedRule(
            Rule(p, hostAnchored, startAnchored, endAnchored, kind, types, notTypes, third, include, exclude),
            exception,
        )
    }

    /** `##selector` or `site.com##selector`. Returns (domains, selector) or null when unsupported. */
    fun parseCosmetic(line: String): Pair<List<String>, String>? {
        val s = line.trim()
        val idx = s.indexOf("##")
        if (idx < 0 || s.contains("#@#") || s.startsWith("!")) return null
        val domainPart = s.substring(0, idx)
        val selector = s.substring(idx + 2).trim()
        if (selector.isEmpty() || selector.length > 300) return null
        val unsupported = listOf(":-abp-", ":xpath", ":has-text", ":matches-", ":contains", ":upward", ":remove", ":style", "+js", ":nth-ancestor", ":min-text")
        if (unsupported.any { selector.contains(it) }) return null
        if (selector.contains('{') || selector.contains('}')) return null
        val domains = if (domainPart.isEmpty()) emptyList() else domainPart.split(',').map { it.trim().lowercase() }
        if (domains.any { it.startsWith("~") || it.isEmpty() }) return null
        return domains to selector
    }
}

/**
 * Decides whether a web request should be blocked, using rules written in the common filter-list syntax
 * (the format used by open-source lists such as EasyList). Built once, then read from many threads.
 */
class FilterEngine private constructor(
    private val blockHost: Map<String, List<Rule>>,
    private val blockToken: Map<String, List<Rule>>,
    private val blockSlow: List<Rule>,
    private val allowHost: Map<String, List<Rule>>,
    private val allowToken: Map<String, List<Rule>>,
    private val allowSlow: List<Rule>,
    private val genericSelectors: List<String>,
    private val hostSelectors: Map<String, List<String>>,
    val networkRuleCount: Int,
) {
    /** The kind of block, or null when the request is fine. */
    fun check(url: String, pageHost: String?, type: ResourceType): BlockKind? {
        val lower = url.lowercase()
        val host = UrlInput.hostOf(lower) ?: return null
        val page = pageHost?.lowercase()
        val hit = find(blockHost, blockToken, blockSlow, lower, host, page, type) ?: return null
        if (find(allowHost, allowToken, allowSlow, lower, host, page, type) != null) return null
        return hit.kind
    }

    fun cosmeticSelectors(pageHost: String?): List<String> {
        val host = pageHost?.lowercase() ?: return genericSelectors
        val result = ArrayList<String>(genericSelectors)
        var h = host
        while (true) {
            hostSelectors[h]?.let { result.addAll(it) }
            val dot = h.indexOf('.')
            if (dot < 0) break
            h = h.substring(dot + 1)
        }
        return result
    }

    private fun find(
        byHost: Map<String, List<Rule>>,
        byToken: Map<String, List<Rule>>,
        slow: List<Rule>,
        url: String,
        host: String,
        pageHost: String?,
        type: ResourceType,
    ): Rule? {
        var h = host
        while (true) {
            byHost[h]?.forEach { if (it.matches(url, host, pageHost, type)) return it }
            val dot = h.indexOf('.')
            if (dot < 0) break
            h = h.substring(dot + 1)
            if (!h.contains('.')) break
        }
        if (byToken.isNotEmpty()) {
            val seen = HashSet<String>()
            val sb = StringBuilder()
            fun flush(): Rule? {
                if (sb.length >= MIN_TOKEN) {
                    val token = sb.toString()
                    if (seen.add(token)) {
                        byToken[token]?.forEach { if (it.matches(url, host, pageHost, type)) return it }
                    }
                }
                sb.setLength(0)
                return null
            }
            for (ch in url) {
                if (ch.isLetterOrDigit()) sb.append(ch) else flush()?.let { return it }
            }
            flush()?.let { return it }
        }
        slow.forEach { if (it.matches(url, host, pageHost, type)) return it }
        return null
    }

    class Builder {
        private val blockHost = HashMap<String, MutableList<Rule>>()
        private val blockToken = HashMap<String, MutableList<Rule>>()
        private val blockSlow = ArrayList<Rule>()
        private val allowHost = HashMap<String, MutableList<Rule>>()
        private val allowToken = HashMap<String, MutableList<Rule>>()
        private val allowSlow = ArrayList<Rule>()
        private val generic = LinkedHashSet<String>()
        private val perHost = HashMap<String, MutableList<String>>()
        private var count = 0

        fun addLines(lines: Sequence<String>, kind: BlockKind): Builder {
            for (line in lines) {
                val parsed = RuleParser.parse(line, kind)
                if (parsed != null) {
                    add(parsed)
                    continue
                }
                if (line.contains("##")) {
                    val cosmetic = RuleParser.parseCosmetic(line) ?: continue
                    val (domains, selector) = cosmetic
                    if (domains.isEmpty()) {
                        if (generic.size < MAX_GENERIC) generic += selector
                    } else {
                        domains.forEach { d -> perHost.getOrPut(d) { ArrayList() } += selector }
                    }
                }
            }
            return this
        }

        private fun add(parsed: ParsedRule) {
            val rule = parsed.rule
            val host = if (parsed.exception) allowHost else blockHost
            val token = if (parsed.exception) allowToken else blockToken
            val slow = if (parsed.exception) allowSlow else blockSlow
            count++
            if (rule.hostAnchored) {
                val domain = rule.pattern.takeWhile { it !in "^/*?:|" }
                if (domain.isNotEmpty() && domain.all { it.isLetterOrDigit() || it == '.' || it == '-' }) {
                    host.getOrPut(domain) { ArrayList() } += rule
                    return
                }
            } else {
                val t = bestToken(rule)
                if (t != null) {
                    token.getOrPut(t) { ArrayList() } += rule
                    return
                }
            }
            if (slow.size < MAX_SLOW) slow += rule else count--
        }

        /** A word that must appear, whole, in any matching URL. Lets us skip almost all rules for each request. */
        private fun bestToken(rule: Rule): String? {
            val p = rule.pattern
            var best: String? = null
            var i = 0
            while (i < p.length) {
                if (p[i].isLetterOrDigit()) {
                    var j = i
                    while (j < p.length && p[j].isLetterOrDigit()) j++
                    val bounded = i > 0 && j < p.length && p[i - 1] != '*' && p[j] != '*'
                    val anchoredStart = i == 0 && rule.startAnchored
                    val anchoredEnd = j == p.length && rule.endAnchored
                    if ((bounded || (anchoredStart && j < p.length && p[j] != '*') || (anchoredEnd && i > 0 && p[i - 1] != '*')) &&
                        j - i >= MIN_TOKEN && (best == null || j - i > best.length)
                    ) {
                        best = p.substring(i, j)
                    }
                    i = j
                } else {
                    i++
                }
            }
            return best
        }

        fun build() = FilterEngine(
            blockHost, blockToken, blockSlow, allowHost, allowToken, allowSlow,
            generic.toList(), perHost, count,
        )
    }

    companion object {
        private const val MIN_TOKEN = 3
        private const val MAX_SLOW = 4000
        private const val MAX_GENERIC = 4000
        val EMPTY: FilterEngine = Builder().build()
    }
}
