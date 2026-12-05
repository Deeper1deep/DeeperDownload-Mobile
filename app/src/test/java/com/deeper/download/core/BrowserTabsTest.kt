package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabsTest {

    private fun tab(id: String, incognito: Boolean = false) = BrowserTabState(id = id, url = "https://$id.example/", incognito = incognito)

    @Test
    fun openAppendsAndRespectsTheLimit() {
        var tabs = emptyList<BrowserTabState>()
        repeat(MAX_TABS) { i ->
            tabs = openBrowserTab(tabs, tab("t$i"))!!
        }
        assertEquals(MAX_TABS, tabs.size)
        assertNull(openBrowserTab(tabs, tab("one-too-many")))
        assertNull(openBrowserTab(tabs, tab("t0"))) // duplicate id
    }

    @Test
    fun closingTheActiveTabSelectsItsNeighbour() {
        val tabs = listOf(tab("a"), tab("b"), tab("c"))
        val (afterMiddle, activeMiddle) = closeBrowserTab(tabs, activeId = "b", closeId = "b", blankId = "blank")
        assertEquals(listOf("a", "c"), afterMiddle.map { it.id })
        assertEquals("c", activeMiddle) // the tab that slid into b's place
        val (afterLast, activeLast) = closeBrowserTab(tabs, activeId = "c", closeId = "c", blankId = "blank")
        assertEquals("b", activeLast) // at the end: the tab before it
    }

    @Test
    fun closingAnInactiveTabKeepsTheActiveOne() {
        val tabs = listOf(tab("a"), tab("b"), tab("c"))
        val (after, active) = closeBrowserTab(tabs, activeId = "a", closeId = "c", blankId = "blank")
        assertEquals(listOf("a", "b"), after.map { it.id })
        assertEquals("a", active)
        val (same, sameActive) = closeBrowserTab(tabs, activeId = "a", closeId = "missing", blankId = "blank")
        assertEquals(tabs, same)
        assertEquals("a", sameActive)
    }

    @Test
    fun closingTheLastTabOpensABlankOne() {
        val (after, active) = closeBrowserTab(listOf(tab("only")), activeId = "only", closeId = "only", blankId = "fresh")
        assertEquals(1, after.size)
        assertEquals("fresh", after[0].id)
        assertEquals("", after[0].url)
        assertTrue(!after[0].incognito)
        assertEquals("fresh", active)
    }

    @Test
    fun snapshotsSkipIncognitoAndKeepOrder() {
        val tabs = listOf(
            tab("a"),
            tab("secret", incognito = true),
            tab("b").copy(desktop = true, textZoom = 150),
        )
        val snapshots = snapshotsOf(tabs)
        assertEquals(listOf("https://a.example/", "https://b.example/"), snapshots.map { it.url })
        assertEquals(TabSnapshot("https://b.example/", "", true, 150), snapshots[1])
    }

    @Test
    fun restoreKeepsTheSavedOrderAndClampsZoom() {
        val snapshots = listOf(
            TabSnapshot("https://one.example/", "One", desktop = false, textZoom = 100),
            TabSnapshot("https://two.example/", "Two", desktop = true, textZoom = 500),
        )
        val restored = restoredTabs(snapshots) { "id-$it" }
        assertEquals(listOf("id-0", "id-1"), restored.map { it.id })
        assertEquals(listOf("One", "Two"), restored.map { it.title })
        assertTrue(restored[1].desktop)
        assertEquals(MAX_TEXT_ZOOM, restored[1].textZoom)
        assertTrue(restored.none { it.incognito })
    }

    @Test
    fun activeIndexAndZoomClamp() {
        val tabs = listOf(tab("a"), tab("b"))
        assertEquals(1, activeTabIndex(tabs, "b"))
        assertEquals(0, activeTabIndex(tabs, "missing"))
        assertEquals(MIN_TEXT_ZOOM, clampTextZoom(10))
        assertEquals(MAX_TEXT_ZOOM, clampTextZoom(999))
        assertEquals(125, clampTextZoom(125))
    }
}
