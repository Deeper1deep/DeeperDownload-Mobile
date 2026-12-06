package com.deeper.download.browser

enum class ResourceType { DOCUMENT, SCRIPT, IMAGE, STYLESHEET, MEDIA, FONT, OTHER, POPUP }

/**
 * What the engine understood when it loaded the lists. Rules the engine does not implement are counted by
 * reason and never guessed, so the dashboard can say exactly how much of a list is in use.
 */
data class FilterDiagnostics(
    val networkRules: Int,
    val cosmeticRules: Int,
    val unsupported: Map<String, Int>,
) {
    val unsupportedTotal: Int get() = unsupported.values.sum()
}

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
    /** `$important`: this block rule wins over exception rules. */
    val important: Boolean = false,
    /** `$denyallow=`: hosts (and their subdomains) the rule never applies to. */
    val denyAllow: List<String> = emptyList(),
    /** A `/regex/` rule; [pattern] is unused when set. */
    val regex: Regex? = null,
) {
    fun matches(url: String, host: String, pageHost: String?, type: ResourceType, explicitType: Boolean = false): Boolean {
        if (explicitType && types?.contains(type) != true) return false
        if (types != null && type !in types) return false
        if (type in notTypes) return false
        if (denyAllow.isNotEmpty() && denyAllow.any { Domains.isSameOrSub(host, it) }) return false
        if (thirdParty != null) {
            val third = pageHost != null && Domains.base(host) != Domains.base(pageHost)
            if (thirdParty != third) return false
        }
        if (domainsInclude.isNotEmpty() && (pageHost == null || domainsInclude.none { Domains.isSameOrSub(pageHost, it) })) return false
        if (domainsExclude.isNotEmpty() && pageHost != null && domainsExclude.any { Domains.isSameOrSub(pageHost, it) }) return false
        return matchesUrl(url)
    }

    private fun matchesUrl(url: String): Boolean {
        if (regex != null) return url.length <= MAX_REGEX_URL && regex.containsMatchIn(url)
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
        private const val MAX_REGEX_URL = 2048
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

/** The outcome of reading one network-rule line: a rule, or the reason it was skipped (null reason: not a network rule). */
internal class Classified(val parsed: ParsedRule?, val skipped: String?)

internal class CosmeticRule(
    val include: List<String>,
    val exclude: List<String>,
    val selector: String,
    val exception: Boolean,
)

internal object RuleParser {
    private val TYPE_NAMES = mapOf(
        "script" to ResourceType.SCRIPT,
        "image" to ResourceType.IMAGE,
        "stylesheet" to ResourceType.STYLESHEET,
        "css" to ResourceType.STYLESHEET,
        "media" to ResourceType.MEDIA,
        "font" to ResourceType.FONT,
        "document" to ResourceType.DOCUMENT,
        "doc" to ResourceType.DOCUMENT,
        "popup" to ResourceType.POPUP,
        "subdocument" to ResourceType.OTHER,
        "frame" to ResourceType.OTHER,
        "xmlhttprequest" to ResourceType.OTHER,
        "xhr" to ResourceType.OTHER,
        "object" to ResourceType.OTHER,
        "ping" to ResourceType.OTHER,
        "websocket" to ResourceType.OTHER,
        "other" to ResourceType.OTHER,
    )

    private const val MAX_REGEX_LENGTH = 300

    /** A group followed by a repeat, e.g. `(a+)+`: the classic way to make a regular expression run for ever. */
    private val NESTED_REPEAT = Regex("""\([^)]*[+*][^)]*\)[+*{]""")

    private val SCRIPTLET_MARKERS = listOf("#$#", "#%#", "##+js", "#@#+js")

    /** Returns null for comments, cosmetic rules and anything this engine does not understand (those are skipped, never guessed). */
    fun parse(line: String, kind: BlockKind): ParsedRule? = classify(line, kind).parsed

    fun classify(line: String, kind: BlockKind): Classified {
        var s = line.trim()
        if (s.isEmpty() || s[0] == '!' || s[0] == '[') return Classified(null, null)
        if (SCRIPTLET_MARKERS.any { s.contains(it) }) return Classified(null, "scriptlet")
        if (s.contains("#?#") || s.contains("#@?#")) return Classified(null, "procedural-cosmetic")
        if (s.contains("##") || s.contains("#@#")) return Classified(null, null) // cosmetic: read by parseCosmetic
        var exception = false
        if (s.startsWith("@@")) {
            exception = true
            s = s.substring(2)
        }
        var options: String? = null
        val dollar = s.lastIndexOf('$')
        if (dollar >= 0) {
            val candidate = s.substring(dollar + 1)
            // A regular expression may end in `$/`; that dollar is not an option separator.
            val regexEnd = s.startsWith("/") && (candidate.isEmpty() || candidate.any { it == '/' || it == ')' || it == '(' || it == '[' })
            if (!regexEnd) {
                options = candidate
                s = s.substring(0, dollar)
            }
        }

        var types: MutableSet<ResourceType>? = null
        val notTypes = HashSet<ResourceType>()
        var third: Boolean? = null
        var important = false
        val include = ArrayList<String>()
        val exclude = ArrayList<String>()
        val denyAllow = ArrayList<String>()
        if (options != null) {
            for (raw in options.split(',')) {
                val opt = raw.trim().lowercase()
                if (opt.isEmpty()) continue
                when {
                    opt == "third-party" || opt == "3p" -> third = true
                    opt == "~third-party" || opt == "1p" || opt == "first-party" || opt == "~3p" -> third = false
                    opt == "important" -> important = true
                    opt == "all" -> Unit // every type, which is what an untyped rule already means
                    opt.startsWith("domain=") -> {
                        for (d in opt.removePrefix("domain=").split('|')) {
                            if (d.isEmpty()) continue
                            if (d.startsWith("~")) exclude += d.substring(1) else include += d
                        }
                    }
                    opt.startsWith("denyallow=") -> {
                        for (d in opt.removePrefix("denyallow=").split('|')) if (d.isNotEmpty()) denyAllow += d
                    }
                    opt.startsWith("~") && TYPE_NAMES.containsKey(opt.substring(1)) -> notTypes += TYPE_NAMES.getValue(opt.substring(1))
                    TYPE_NAMES.containsKey(opt) -> {
                        if (types == null) types = HashSet()
                        types.add(TYPE_NAMES.getValue(opt))
                    }
                    else -> return Classified(null, "option:" + opt.substringBefore('=').removePrefix("~"))
                }
            }
        }

        if (s.length > 2 && s.startsWith("/") && s.endsWith("/")) {
            val body = s.substring(1, s.length - 1)
            if (body.length > MAX_REGEX_LENGTH || NESTED_REPEAT.containsMatchIn(body)) return Classified(null, "regex-unsafe")
            val regex = try {
                Regex(body, RegexOption.IGNORE_CASE)
            } catch (e: Exception) {
                return Classified(null, "regex-invalid")
            }
            return Classified(
                ParsedRule(
                    Rule("", false, false, false, kind, types, notTypes, third, include, exclude, important, denyAllow, regex),
                    exception,
                ),
                null,
            )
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
        if (p.isEmpty() || p == "*" || p == "^") return Classified(null, "too-generic")
        return Classified(
            ParsedRule(
                Rule(p, hostAnchored, startAnchored, endAnchored, kind, types, notTypes, third, include, exclude, important, denyAllow),
                exception,
            ),
            null,
        )
    }

    private val COSMETIC_UNSUPPORTED =
        listOf(":-abp-", ":xpath", ":has-text", ":matches-", ":contains", ":upward", ":remove", ":style", "+js", ":nth-ancestor", ":min-text", ":watch-attr", ":others")

    /** `##selector`, `site.com,~other.com##selector` or the exception form `site.com#@#selector`; null when it is not a cosmetic line or is unsupported. */
    fun parseCosmetic(line: String): Pair<List<String>, String>? {
        val c = parseCosmeticRule(line).first ?: return null
        if (c.exception || c.exclude.isNotEmpty()) return null
        return c.include to c.selector
    }

    /** The rule, or the reason a cosmetic-looking line was skipped. A line that is not cosmetic gives (null, null). */
    fun parseCosmeticRule(line: String): Pair<CosmeticRule?, String?> {
        val s = line.trim()
        if (s.startsWith("!")) return null to null
        val exceptionAt = s.indexOf("#@#")
        val hideAt = s.indexOf("##")
        val exception = exceptionAt >= 0 && (hideAt < 0 || exceptionAt < hideAt)
        val idx = if (exception) exceptionAt else hideAt
        if (idx < 0) return null to null
        val domainPart = s.substring(0, idx)
        val selector = s.substring(idx + 3 - (if (exception) 0 else 1)).trim()
        if (selector.isEmpty() || selector.length > 300) return null to "cosmetic-selector"
        if (COSMETIC_UNSUPPORTED.any { selector.contains(it) }) return null to "cosmetic-procedural"
        if (selector.contains('{') || selector.contains('}')) return null to "cosmetic-selector"
        val include = ArrayList<String>()
        val exclude = ArrayList<String>()
        if (domainPart.isNotEmpty()) {
            for (raw in domainPart.split(',')) {
                val d = raw.trim().lowercase()
                if (d.isEmpty()) return null to "cosmetic-domain"
                if (d.startsWith("~")) exclude += d.substring(1) else include += d
            }
        }
        return CosmeticRule(include, exclude, selector, exception) to null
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
    private val genericSelectors: List<Cosm>,
    private val hostSelectors: Map<String, List<Cosm>>,
    private val cosmeticExceptions: Map<String, Set<String>>,
    val networkRuleCount: Int,
    val diagnostics: FilterDiagnostics,
) {
    internal class Cosm(val selector: String, val exclude: List<String>)

    /**
     * The kind of block, or null when the request is fine. With [explicitType] only rules that name [type]
     * (such as `$document`) can block, so a plain host rule never stops a whole page by itself.
     */
    fun check(url: String, pageHost: String?, type: ResourceType, explicitType: Boolean = false): BlockKind? {
        val lower = url.lowercase()
        val host = UrlInput.hostOf(lower) ?: return null
        val page = pageHost?.lowercase()
        val hit = find(blockHost, blockToken, blockSlow, lower, host, page, type, explicitType) ?: return null
        if (!hit.important && find(allowHost, allowToken, allowSlow, lower, host, page, type, false) != null) return null
        return hit.kind
    }

    fun cosmeticSelectors(pageHost: String?): List<String> {
        val host = pageHost?.lowercase()
        val result = LinkedHashSet<String>()
        genericSelectors.forEach { if (!excluded(it, host)) result += it.selector }
        val chain = ArrayList<String>()
        if (host != null) {
            var h: String = host!!
            while (true) {
                chain += h
                hostSelectors[h]?.forEach { if (!excluded(it, host)) result += it.selector }
                val dot = h.indexOf('.')
                if (dot < 0) break
                h = h.substring(dot + 1)
            }
        }
        if (cosmeticExceptions.isNotEmpty()) {
            cosmeticExceptions[""]?.let { result.removeAll(it) }
            chain.forEach { h -> cosmeticExceptions[h]?.let { result.removeAll(it) } }
        }
        return result.toList()
    }

    private fun excluded(c: Cosm, host: String?): Boolean =
        host != null && c.exclude.isNotEmpty() && c.exclude.any { Domains.isSameOrSub(host, it) }

    private fun find(
        byHost: Map<String, List<Rule>>,
        byToken: Map<String, List<Rule>>,
        slow: List<Rule>,
        url: String,
        host: String,
        pageHost: String?,
        type: ResourceType,
        explicitType: Boolean,
    ): Rule? {
        var h = host
        while (true) {
            byHost[h]?.forEach { if (it.matches(url, host, pageHost, type, explicitType)) return it }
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
                        byToken[token]?.forEach { if (it.matches(url, host, pageHost, type, explicitType)) return it }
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
        slow.forEach { if (it.matches(url, host, pageHost, type, explicitType)) return it }
        return null
    }

    class Builder {
        private val blockHost = HashMap<String, MutableList<Rule>>()
        private val blockToken = HashMap<String, MutableList<Rule>>()
        private val blockSlow = ArrayList<Rule>()
        private val allowHost = HashMap<String, MutableList<Rule>>()
        private val allowToken = HashMap<String, MutableList<Rule>>()
        private val allowSlow = ArrayList<Rule>()
        private val generic = LinkedHashMap<String, Cosm>()
        private val perHost = HashMap<String, MutableList<Cosm>>()
        private val exceptions = HashMap<String, MutableSet<String>>()
        private val unsupported = HashMap<String, Int>()
        private var count = 0
        private var cosmeticCount = 0
        private var regexCount = 0

        private fun skip(reason: String) {
            unsupported[reason] = (unsupported[reason] ?: 0) + 1
        }

        fun addLines(lines: Sequence<String>, kind: BlockKind): Builder {
            for (line in lines) {
                val c = RuleParser.classify(line, kind)
                if (c.parsed != null) {
                    add(c.parsed)
                    continue
                }
                if (c.skipped != null) {
                    skip(c.skipped)
                    continue
                }
                if (line.contains("##") || line.contains("#@#")) {
                    val (rule, reason) = RuleParser.parseCosmeticRule(line)
                    if (rule == null) {
                        if (reason != null) skip(reason)
                        continue
                    }
                    addCosmetic(rule)
                }
            }
            return this
        }

        private fun addCosmetic(rule: CosmeticRule) {
            if (rule.exception) {
                // `site#@#sel` turns the selector off on that site; with no site it is off everywhere.
                val keys = if (rule.include.isEmpty()) listOf("") else rule.include
                keys.forEach { exceptions.getOrPut(it) { HashSet() } += rule.selector }
                return
            }
            if (rule.include.isEmpty()) {
                if (generic.size >= MAX_GENERIC) return
                val prev = generic[rule.selector]
                // The same selector listed with different exclusions is shown unless every list excludes the site; keep the first.
                if (prev == null) generic[rule.selector] = Cosm(rule.selector, rule.exclude)
            } else {
                rule.include.forEach { d -> perHost.getOrPut(d) { ArrayList() } += Cosm(rule.selector, rule.exclude) }
            }
            cosmeticCount++
        }

        private fun add(parsed: ParsedRule) {
            val rule = parsed.rule
            val host = if (parsed.exception) allowHost else blockHost
            val token = if (parsed.exception) allowToken else blockToken
            val slow = if (parsed.exception) allowSlow else blockSlow
            count++
            if (rule.regex != null) {
                if (regexCount < MAX_REGEX) {
                    regexCount++
                    slow += rule
                } else {
                    count--
                    skip("regex-limit")
                }
                return
            }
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
            if (slow.size < MAX_SLOW) slow += rule else {
                count--
                skip("slow-limit")
            }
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
            generic.values.toList(), perHost, exceptions, count,
            FilterDiagnostics(count, cosmeticCount, unsupported.toMap()),
        )
    }

    companion object {
        private const val MIN_TOKEN = 3
        private const val MAX_SLOW = 4000
        private const val MAX_REGEX = 600
        private const val MAX_GENERIC = 4000
        val EMPTY: FilterEngine = Builder().build()
    }
}
