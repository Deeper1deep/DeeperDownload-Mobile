package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AdblockRulesTest {

    private fun kind(line: String) = checkRuleLine(line).kind

    @Test
    fun commentsHeadersAndBlanks() {
        assertEquals(RuleLineKind.EMPTY, kind(""))
        assertEquals(RuleLineKind.EMPTY, kind("   "))
        assertEquals(RuleLineKind.COMMENT, kind("! a comment"))
        assertEquals(RuleLineKind.HEADER, kind("[Adblock Plus 2.0]"))
    }

    @Test
    fun validNetworkRules() {
        assertEquals(RuleLineKind.NETWORK, kind("||ads.example.com^"))
        assertEquals(RuleLineKind.NETWORK, kind("||ads.example.com^\$third-party"))
        assertEquals(RuleLineKind.NETWORK, kind("||cdn.example.com/banner/*"))
        assertEquals(RuleLineKind.NETWORK, kind("@@||example.com^\$document"))
        assertEquals(RuleLineKind.NETWORK, kind("|https://ads.example.com/"))
        assertEquals(RuleLineKind.NETWORK, kind("example.com/banner.js"))
        assertEquals(RuleLineKind.NETWORK, kind("ads.example.com^\$image,~third-party"))
        assertEquals(RuleLineKind.NETWORK, kind("/banner\\d+/"))
    }

    @Test
    fun validCosmeticRules() {
        assertEquals(RuleLineKind.COSMETIC, kind("example.com##.ad-banner"))
        assertEquals(RuleLineKind.COSMETIC, kind("##.global-ad"))
        assertEquals(RuleLineKind.COSMETIC, kind("example.com#@#.allowed"))
        assertEquals(RuleLineKind.COSMETIC, kind("example.com##div > .sponsored"))
    }

    @Test
    fun invalidLinesAreFlagged() {
        assertEquals(RuleLineKind.INVALID, kind("||"))
        assertEquals(RuleLineKind.INVALID, kind("||^\$image"))
        assertEquals(RuleLineKind.INVALID, kind("||exa mple.com^"))
        assertEquals(RuleLineKind.INVALID, kind("/unclosed-regex"))
        assertEquals(RuleLineKind.INVALID, kind("example.com##"))
        assertEquals(RuleLineKind.INVALID, kind("example.com\$"))
        assertEquals(RuleLineKind.INVALID, kind("example.com\$bad option"))
        assertEquals(RuleLineKind.INVALID, kind("justoneword"))
        assertEquals(RuleLineKind.INVALID, kind("@@"))
    }

    @Test
    fun invalidLineNumbersAreOneBased() {
        val text = "! comment\n||ads.example.com^\n||\nexample.com##.ad\njustoneword"
        assertEquals(listOf(3, 5), invalidRuleLineNumbers(text))
        assertEquals(emptyList<Int>(), invalidRuleLineNumbers("||ads.example.com^"))
    }
}
