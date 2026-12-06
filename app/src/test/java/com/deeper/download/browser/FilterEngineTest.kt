package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterEngineTest {
    private fun engine(vararg rules: String, kind: BlockKind = BlockKind.AD) =
        FilterEngine.Builder().addLines(rules.asSequence(), kind).build()

    private fun FilterEngine.blocks(url: String, page: String? = "news.example.org", type: ResourceType = ResourceType.SCRIPT) =
        check(url, page, type) != null

    @Test
    fun hostAnchoredRuleBlocksTheHostAndItsSubdomains() {
        val e = engine("||ads.example.com^")
        assertTrue(e.blocks("https://ads.example.com/x.js"))
        assertTrue(e.blocks("https://cdn.ads.example.com/a/b.js"))
        assertTrue(e.blocks("https://ads.example.com"))
        assertTrue(!e.blocks("https://notads.example.com/x.js"))
        assertTrue(!e.blocks("https://example.com/?u=ads.example.com"))
        assertTrue(!e.blocks("https://ads.example.community/x.js"))
    }

    @Test
    fun hostAnchoredRuleWithPath() {
        val e = engine("||example.com/banners/")
        assertTrue(e.blocks("https://example.com/banners/1.png", type = ResourceType.IMAGE))
        assertTrue(!e.blocks("https://example.com/news/1.png", type = ResourceType.IMAGE))
    }

    @Test
    fun plainSubstringAndWildcardRules() {
        val e = engine("/adserver/*", "/promo/*/img")
        assertTrue(e.blocks("https://site.org/adserver/x"))
        assertTrue(e.blocks("https://site.org/promo/2024/img.png"))
        assertTrue(!e.blocks("https://site.org/adservers/x"))
    }

    @Test
    fun exceptionRulesWin() {
        val e = engine("||ads.example.com^", "@@||ads.example.com/allowed.js")
        assertTrue(e.blocks("https://ads.example.com/other.js"))
        assertTrue(!e.blocks("https://ads.example.com/allowed.js"))
    }

    @Test
    fun thirdPartyOption() {
        val e = engine("||tracker.net^\$third-party")
        assertTrue(e.blocks("https://tracker.net/t.js", page = "news.example.org"))
        assertTrue(!e.blocks("https://tracker.net/t.js", page = "tracker.net"))
        assertTrue(!e.blocks("https://tracker.net/t.js", page = "www.tracker.net"))
    }

    @Test
    fun typeOptions() {
        val e = engine("||cdn.example.com^\$script", "||img.example.com^\$~image")
        assertTrue(e.blocks("https://cdn.example.com/a", type = ResourceType.SCRIPT))
        assertTrue(!e.blocks("https://cdn.example.com/a", type = ResourceType.IMAGE))
        assertTrue(e.blocks("https://img.example.com/a", type = ResourceType.SCRIPT))
        assertTrue(!e.blocks("https://img.example.com/a", type = ResourceType.IMAGE))
    }

    @Test
    fun domainOption() {
        val e = engine("/ads.js\$domain=a.com|~b.a.com")
        assertTrue(e.blocks("https://x.org/ads.js", page = "a.com"))
        assertTrue(e.blocks("https://x.org/ads.js", page = "www.a.com"))
        assertTrue(!e.blocks("https://x.org/ads.js", page = "b.a.com"))
        assertTrue(!e.blocks("https://x.org/ads.js", page = "other.com"))
    }

    @Test
    fun startAndEndAnchors() {
        val e = engine("|https://exact.example.com/ad|", "swf|")
        assertTrue(e.blocks("https://exact.example.com/ad"))
        assertTrue(!e.blocks("https://exact.example.com/ad2"))
        assertTrue(e.blocks("https://a.org/movie.swf"))
        assertTrue(!e.blocks("https://a.org/movie.swf.txt"))
    }

    @Test
    fun matchingIsCaseInsensitive() {
        assertTrue(engine("||Ads.Example.com^").blocks("HTTPS://ADS.example.COM/X.JS"))
    }

    @Test
    fun unsupportedRulesAreSkippedNotGuessed() {
        val e = engine(
            "||b.com^\$removeparam=x",
            "||c.com^\$redirect=noopjs",
            "! a comment",
            "[Adblock Plus 2.0]",
            "",
            "example.org#?#div:has(p)",
            "example.org##+js(aopr, x)",
            "/(a+)+\$/",
        )
        assertEquals(0, e.networkRuleCount)
        assertTrue(!e.blocks("https://b.com/x"))
        assertTrue(!e.blocks("https://c.com/x"))
        val d = e.diagnostics
        assertEquals(1, d.unsupported["option:removeparam"])
        assertEquals(1, d.unsupported["option:redirect"])
        assertEquals(1, d.unsupported["procedural-cosmetic"])
        assertEquals(1, d.unsupported["scriptlet"])
        assertEquals(1, d.unsupported["regex-unsafe"])
        assertEquals(5, d.unsupportedTotal)
    }

    @Test
    fun reportsTheKindOfTheList() {
        val e = FilterEngine.Builder()
            .addLines(sequenceOf("||ads.net^"), BlockKind.AD)
            .addLines(sequenceOf("||stats.net^"), BlockKind.TRACKER)
            .build()
        assertEquals(BlockKind.AD, e.check("https://ads.net/a", "x.org", ResourceType.SCRIPT))
        assertEquals(BlockKind.TRACKER, e.check("https://stats.net/a", "x.org", ResourceType.SCRIPT))
        assertNull(e.check("https://fine.net/a", "x.org", ResourceType.SCRIPT))
    }

    @Test
    fun cosmeticSelectorsFollowTheSite() {
        val e = engine("##.ad-box", "news.org##.sidebar-ad", "other.org##.x", "##div:has-text(Sponsored)")
        assertEquals(listOf(".ad-box"), e.cosmeticSelectors(null))
        assertEquals(listOf(".ad-box", ".sidebar-ad"), e.cosmeticSelectors("www.news.org"))
        assertEquals(listOf(".ad-box"), e.cosmeticSelectors("example.net"))
    }

    @Test
    fun emptyEngineBlocksNothing() {
        assertTrue(!FilterEngine.EMPTY.blocks("https://ads.example.com/x.js"))
    }
}

class DomainsTest {
    @Test
    fun baseDomain() {
        assertEquals("example.com", Domains.base("a.b.example.com"))
        assertEquals("example.co.uk", Domains.base("www.example.co.uk"))
        assertEquals("example.com", Domains.base("example.com"))
        assertEquals("10.0.0.1", Domains.base("10.0.0.1"))
    }
}

class UrlInputTest {
    @Test
    fun linksPassThrough() {
        assertEquals("https://example.com/a?b=1", UrlInput.resolve("https://example.com/a?b=1"))
        assertEquals("http://example.com", UrlInput.resolve("  http://example.com "))
    }

    @Test
    fun hostLikeTextGetsHttps() {
        assertEquals("https://example.com", UrlInput.resolve("example.com"))
        assertEquals("https://example.com/path?x=1", UrlInput.resolve("example.com/path?x=1"))
        assertEquals("https://localhost:8080", UrlInput.resolve("localhost:8080"))
        assertEquals("https://192.168.1.1", UrlInput.resolve("192.168.1.1"))
    }

    @Test
    fun anythingElseIsASearch() {
        assertEquals("https://www.google.com/search?q=hello+world", UrlInput.resolve("hello world"))
        assertEquals("https://www.google.com/search?q=hello", UrlInput.resolve("hello"))
        assertEquals("https://www.google.com/search?q=a+b.com", UrlInput.resolve("a b.com"))
        assertNull(UrlInput.resolve("   "))
    }

    @Test
    fun hostHelpers() {
        assertEquals("example.com", UrlInput.displayHost("https://www.example.com/a/b?c"))
        assertEquals("example.com", UrlInput.hostOf("https://user@Example.com:8080/a"))
        assertNull(UrlInput.hostOf("about:blank"))
    }
}
