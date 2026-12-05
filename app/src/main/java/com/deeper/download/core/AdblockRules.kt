package com.deeper.download.core

/** What one line of a custom-rules text is. */
enum class RuleLineKind { EMPTY, COMMENT, HEADER, COSMETIC, NETWORK, INVALID }

/**
 * The verdict for one rule line. [problem] is a short developer-facing
 * reason for an invalid line (the UI shows its own wording); it is null for
 * valid lines.
 */
data class RuleCheck(val kind: RuleLineKind, val problem: String? = null) {
    val valid: Boolean get() = kind != RuleLineKind.INVALID
}

private val OPTION_TOKEN = Regex("""~?[a-zA-Z0-9_-]+(=[^,\s]+)?""")
private val HOST_CHARS = Regex("""[a-zA-Z0-9.\-:]+""")

/**
 * Checks one line of Adblock-style rules, the subset the app's filter
 * engine understands:
 *
 * - blank lines, `!` comments and `[Adblock …]` headers are fine;
 * - cosmetic rules (`example.com##.ad-banner`, `##.global-ad`, and the
 *   `#@#` / `#?#` forms) need a non-empty selector; the domain part may be
 *   empty and the selector may contain spaces;
 * - network rules (`||ads.example.com^`, `|https://…`, `/regex/`,
 *   `example.com/banner`, optional `@@` exception prefix and `$options`)
 *   must not contain spaces, a `||` rule needs a real host, a regex must be
 *   closed, and `$` must be followed by well-formed options.
 *
 * Anything else is INVALID. The engine ignores lines it cannot parse, so
 * an invalid line here means "this line will not do anything".
 */
fun checkRuleLine(rawLine: String): RuleCheck {
    val line = rawLine.trim()
    if (line.isEmpty()) return RuleCheck(RuleLineKind.EMPTY)
    if (line.startsWith("!")) return RuleCheck(RuleLineKind.COMMENT)
    if (line.startsWith("[") && line.endsWith("]")) return RuleCheck(RuleLineKind.HEADER)

    // Cosmetic rules first: their selectors may legitimately contain spaces.
    val markerAt = listOf("##", "#@#", "#?#")
        .map { marker -> line.indexOf(marker) to marker }
        .filter { it.first >= 0 }
        .minByOrNull { it.first }
    if (markerAt != null) {
        val (at, marker) = markerAt
        val domainPart = line.substring(0, at).removePrefix("@@")
        if (domainPart.any { it.isWhitespace() }) return RuleCheck(RuleLineKind.INVALID, "spaces in the domain part")
        if (line.substring(at + marker.length).isBlank()) return RuleCheck(RuleLineKind.INVALID, "empty selector")
        return RuleCheck(RuleLineKind.COSMETIC)
    }

    if (line.any { it.isWhitespace() }) return RuleCheck(RuleLineKind.INVALID, "contains spaces")

    var rule = line.removePrefix("@@")
    if (rule.isEmpty()) return RuleCheck(RuleLineKind.INVALID, "empty rule")

    val dollar = rule.indexOf('$')
    if (dollar >= 0) {
        val options = rule.substring(dollar + 1)
        if (options.isEmpty()) return RuleCheck(RuleLineKind.INVALID, "empty options")
        if (options.split(',').any { !OPTION_TOKEN.matches(it) }) {
            return RuleCheck(RuleLineKind.INVALID, "malformed option")
        }
        rule = rule.substring(0, dollar)
        if (rule.isEmpty()) return RuleCheck(RuleLineKind.INVALID, "empty rule")
    }

    if (rule.startsWith("/")) {
        return if (rule.length >= 3 && rule.endsWith("/")) {
            RuleCheck(RuleLineKind.NETWORK)
        } else {
            RuleCheck(RuleLineKind.INVALID, "unclosed regex")
        }
    }
    if (rule.startsWith("||")) {
        val host = rule.drop(2).takeWhile { it != '^' && it != '/' && it != '*' }
        if (host.isEmpty()) return RuleCheck(RuleLineKind.INVALID, "missing host")
        if (!HOST_CHARS.matches(host)) return RuleCheck(RuleLineKind.INVALID, "bad host")
        return RuleCheck(RuleLineKind.NETWORK)
    }
    // A bare pattern needs something rule-like in it; a lone word is a typo, not a rule.
    if (rule.none { it == '.' || it == '/' || it == '*' || it == '|' || it == '^' }) {
        return RuleCheck(RuleLineKind.INVALID, "not a rule")
    }
    return RuleCheck(RuleLineKind.NETWORK)
}

/** Checks every line of a rules text, in order. */
fun checkRulesText(text: String): List<RuleCheck> = text.lines().map { checkRuleLine(it) }

/** The 1-based numbers of the lines that will not do anything, for the editor's warning. */
fun invalidRuleLineNumbers(text: String): List<Int> =
    checkRulesText(text).mapIndexedNotNull { index, check -> if (check.kind == RuleLineKind.INVALID) index + 1 else null }
