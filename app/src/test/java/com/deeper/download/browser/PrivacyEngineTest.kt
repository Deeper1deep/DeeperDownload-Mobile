package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyEngineTest {
    private fun engine(vararg rules: String, kind: BlockKind = BlockKind.AD) =
        FilterEngine.Builder().addLines(rules.asSequence(), kind).build()

    @Test
    fun regexRulesMatch() {
        val e = engine("/banner[0-9]+\\.gif/")
        assertEquals(BlockKind.AD, e.check("https://x.org/img/banner42.gif", "a.org", ResourceType.IMAGE))
        assertNull(e.check("https://x.org/img/banner.gif", "a.org", ResourceType.IMAGE))
        assertEquals(1, e.networkRuleCount)
    }

    @Test
    fun regexEndingInDollarIsNotAnOptionList() {
        val e = engine("/track\\.js$/")
        assertEquals(BlockKind.AD, e.check("https://x.org/a/track.js", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://x.org/a/track.js2", "a.org", ResourceType.SCRIPT))
    }

    @Test
    fun regexWithOptionsKeepsTheOptions() {
        val e = engine("/ads[0-9]/\$script")
        assertEquals(BlockKind.AD, e.check("https://x.org/ads1", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://x.org/ads1", "a.org", ResourceType.IMAGE))
    }

    @Test
    fun dangerousRegexIsRefusedAndCounted() {
        val e = engine("/(a+)+b/", "/(/")
        assertEquals(0, e.networkRuleCount)
        assertEquals(1, e.diagnostics.unsupported["regex-unsafe"])
        assertEquals(1, e.diagnostics.unsupported["regex-invalid"])
    }

    @Test
    fun importantBeatsException() {
        val e = engine("||ads.net^\$important", "@@||ads.net^")
        assertEquals(BlockKind.AD, e.check("https://ads.net/a", "x.org", ResourceType.SCRIPT))
        val plain = engine("||ads.net^", "@@||ads.net^")
        assertNull(plain.check("https://ads.net/a", "x.org", ResourceType.SCRIPT))
    }

    @Test
    fun popupRulesOnlyApplyToPopups() {
        val e = engine("||pop.net^\$popup")
        assertEquals(BlockKind.AD, e.check("https://pop.net/x", "a.org", ResourceType.POPUP))
        assertNull(e.check("https://pop.net/x", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://pop.net/x", "a.org", ResourceType.DOCUMENT))
    }

    @Test
    fun documentRuleBlocksPageOnlyWhenExplicit() {
        val e = engine("||bad.net^\$document", "||host-only.net^")
        assertEquals(BlockKind.AD, e.check("https://bad.net/", null, ResourceType.DOCUMENT, explicitType = true))
        assertNull(e.check("https://host-only.net/", null, ResourceType.DOCUMENT, explicitType = true))
        // The host-only rule still counts as a match for the unrequested-redirect check.
        assertEquals(BlockKind.AD, e.check("https://host-only.net/", null, ResourceType.DOCUMENT))
    }

    @Test
    fun thirdPartyAndFirstPartyDistinction() {
        val e = engine("||cdn.example.com^\$third-party", "||own.example.com^\$~third-party")
        assertEquals(BlockKind.AD, e.check("https://cdn.example.com/a.js", "other.org", ResourceType.SCRIPT))
        assertNull(e.check("https://cdn.example.com/a.js", "www.example.com", ResourceType.SCRIPT))
        assertEquals(BlockKind.AD, e.check("https://own.example.com/a.js", "example.com", ResourceType.SCRIPT))
        assertNull(e.check("https://own.example.com/a.js", "other.org", ResourceType.SCRIPT))
    }

    @Test
    fun domainRestrictionAndTypeRestriction() {
        val e = engine("||x.net^\$script,domain=a.org|~b.a.org")
        assertEquals(BlockKind.AD, e.check("https://x.net/s.js", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://x.net/s.js", "b.a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://x.net/s.js", "c.org", ResourceType.SCRIPT))
        assertNull(e.check("https://x.net/i.png", "a.org", ResourceType.IMAGE))
    }

    @Test
    fun denyAllowSkipsListedHosts() {
        val e = engine("adjs/*\$script,denyallow=good.net|fine.net")
        assertEquals(1, e.networkRuleCount)
        assertEquals(BlockKind.AD, e.check("https://other.net/adjs/a.js", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://good.net/adjs/a.js", "a.org", ResourceType.SCRIPT))
        assertNull(e.check("https://cdn.fine.net/adjs/a.js", "a.org", ResourceType.SCRIPT))
    }

    @Test
    fun cosmeticExceptionsAndExclusions() {
        val e = engine("##.ad", "##.banner", "news.org#@#.banner", "a.org,b.org##.x", "other.org#@#.ad")
        assertTrue(".banner" in e.cosmeticSelectors("example.net"))
        assertFalse(".banner" in e.cosmeticSelectors("news.org"))
        assertFalse(".banner" in e.cosmeticSelectors("www.news.org"))
        assertTrue(".ad" in e.cosmeticSelectors("example.net"))
        assertFalse(".ad" in e.cosmeticSelectors("sub.other.org"))
        assertTrue(".x" in e.cosmeticSelectors("b.org"))
        assertFalse(".x" in e.cosmeticSelectors("c.org"))
    }

    @Test
    fun cosmeticExcludedSiteDoesNotGetGenericSelector() {
        val e = engine("~shop.org##.promo")
        assertTrue(".promo" in e.cosmeticSelectors("news.org"))
        assertFalse(".promo" in e.cosmeticSelectors("www.shop.org"))
    }

    @Test
    fun diagnosticsCountWhatIsInUse() {
        val e = engine("||a.com^", "||b.com^", "##.ad", "x.org##.y", "x.org##:xpath(//a)")
        assertEquals(2, e.diagnostics.networkRules)
        assertEquals(2, e.diagnostics.cosmeticRules)
        assertEquals(1, e.diagnostics.unsupported["cosmetic-procedural"])
    }

    @Test
    fun trackerKindIsKeptForTheTrackingSwitch() {
        val e = FilterEngine.Builder().addLines(sequenceOf("||stats.net^"), BlockKind.TRACKER).build()
        assertEquals(BlockKind.TRACKER, e.check("https://stats.net/p", "a.org", ResourceType.SCRIPT))
    }
}

class ExternalLinksTest {
    @Test
    fun blockedSchemes() {
        assertTrue(ExternalLinks.isBlockedScheme("file"))
        assertTrue(ExternalLinks.isBlockedScheme("CONTENT"))
        assertTrue(ExternalLinks.isBlockedScheme("javascript"))
        assertTrue(ExternalLinks.isBlockedScheme(null))
        assertFalse(ExternalLinks.isBlockedScheme("tel"))
        assertFalse(ExternalLinks.isBlockedScheme("market"))
    }

    @Test
    fun downloadAddressesAreHttpOnly() {
        assertTrue(ExternalLinks.isDownloadAddress("https://a.org/f.zip"))
        assertTrue(ExternalLinks.isDownloadAddress(" HTTP://a.org/f.zip"))
        assertFalse(ExternalLinks.isDownloadAddress("file:///sdcard/x"))
        assertFalse(ExternalLinks.isDownloadAddress("content://x/y"))
        assertFalse(ExternalLinks.isDownloadAddress("javascript:alert(1)"))
        assertFalse(ExternalLinks.isDownloadAddress(null))
    }

    @Test
    fun intentTargets() {
        assertFalse(ExternalLinks.isSafeIntentTarget("com.deeper.download", "https", "com.deeper.download"))
        assertFalse(ExternalLinks.isSafeIntentTarget("com.other", "file", "com.deeper.download"))
        assertTrue(ExternalLinks.isSafeIntentTarget("com.other", "https", "com.deeper.download"))
        assertTrue(ExternalLinks.isSafeIntentTarget(null, null, "com.deeper.download"))
    }
}

class ServiceWorkerGuardLogicTest {
    @Test
    fun pageHostComesFromOriginOrReferer() {
        assertEquals("shop.example.com", ServiceWorkerGuard.hostOfHeader("https://shop.example.com"))
        assertEquals("a.org", ServiceWorkerGuard.hostOfHeader("https://A.org/path?q=1"))
        assertNull(ServiceWorkerGuard.hostOfHeader(null))
        assertNull(ServiceWorkerGuard.hostOfHeader(""))
    }

    @Test
    fun requestTypeFromPathAndAccept() {
        assertEquals(ResourceType.SCRIPT, resourceTypeOf("/a/b.JS", null))
        assertEquals(ResourceType.IMAGE, resourceTypeOf("/pixel", "image/webp,*/*"))
        assertEquals(ResourceType.OTHER, resourceTypeOf("/api", "application/json"))
    }
}
