package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabsAdvancedTest {

    private fun tab(
        id: String,
        url: String = "https://$id.example/",
        incognito: Boolean = false,
        pinned: Boolean = false,
        lastActiveAt: Long = 0,
    ) = BrowserTabState(id = id, url = url, incognito = incognito, pinned = pinned, lastActiveAt = lastActiveAt)

    @Test
    fun pinnedTabsOpenAfterTheLastPinnedOne() {
        var tabs = listOf(tab("p1", pinned = true), tab("a"), tab("b"))
        tabs = openBrowserTab(tabs, tab("p2", pinned = true))!!
        assertEquals(listOf("p1", "p2", "a", "b"), tabs.map { it.id })
        tabs = openBrowserTab(tabs, tab("c"))!!
        assertEquals(listOf("p1", "p2", "a", "b", "c"), tabs.map { it.id })
    }

    @Test
    fun pinningMovesIntoThePinnedBlockAndBack() {
        var tabs = listOf(tab("p1", pinned = true), tab("a"), tab("b"))
        tabs = pinBrowserTab(tabs, "b", true)
        assertEquals(listOf("p1", "b", "a"), tabs.map { it.id })
        tabs = pinBrowserTab(tabs, "p1", false)
        assertEquals(listOf("b", "p1", "a"), tabs.map { it.id })
        // Unpinning an already unpinned tab and unknown ids are no-ops.
        assertEquals(tabs, pinBrowserTab(tabs, "a", false))
        assertEquals(tabs, pinBrowserTab(tabs, "nope", true))
    }

    @Test
    fun movingKeepsPinnedInsideTheirBlock() {
        val tabs = listOf(tab("p1", pinned = true), tab("p2", pinned = true), tab("a"), tab("b"), tab("c"))
        // Plain reorder inside the unpinned block.
        assertEquals(listOf("p1", "p2", "b", "c", "a"), moveBrowserTab(tabs, "a", 4).map { it.id })
        // An unpinned tab dragged into the pinned block lands just after it.
        assertEquals(listOf("p1", "p2", "c", "a", "b"), moveBrowserTab(tabs, "c", 0).map { it.id })
        // A pinned tab cannot be dragged out of it.
        assertEquals(listOf("p2", "p1", "a", "b", "c"), moveBrowserTab(tabs, "p1", 3).map { it.id })
        // Same place and unknown id: unchanged.
        assertEquals(tabs, moveBrowserTab(tabs, "b", 3))
        assertEquals(tabs, moveBrowserTab(tabs, "nope", 1))
    }

    @Test
    fun closeOthersKeepsTheTabAndThePinnedOnes() {
        val tabs = listOf(tab("p", pinned = true), tab("a"), tab("b"), tab("c"))
        val (after, closed) = closeOtherBrowserTabs(tabs, "b")
        assertEquals(listOf("p", "b"), after.map { it.id })
        assertEquals(listOf("a", "c"), closed)
        // Unknown keep-id: nothing changes.
        val (same, none) = closeOtherBrowserTabs(tabs, "nope")
        assertEquals(tabs, same)
        assertTrue(none.isEmpty())
    }

    @Test
    fun closeToRightKeepsPinnedAndFixesTheActiveTab() {
        val tabs = listOf(tab("a"), tab("b"), tab("c"), tab("d"))
        val (after, closed, active) = closeBrowserTabsToRight(tabs, activeId = "c", fromId = "a")
        assertEquals(listOf("a"), after.map { it.id })
        assertEquals(listOf("b", "c", "d"), closed)
        assertEquals("a", active) // the active tab was closed: the anchor tab takes over
        // A pinned tab to the right survives.
        val withPin = listOf(tab("a"), tab("b"), tab("p", pinned = true))
        val (after2, closed2, active2) = closeBrowserTabsToRight(withPin, activeId = "a", fromId = "a")
        assertEquals(listOf("a", "p"), after2.map { it.id })
        assertEquals(listOf("b"), closed2)
        assertEquals("a", active2)
    }

    @Test
    fun touchUpdatesOnlyTheActivityStamp() {
        val tabs = listOf(tab("a", lastActiveAt = 1), tab("b", lastActiveAt = 2))
        val after = touchBrowserTab(tabs, "a", 99)
        assertEquals(99, after.first { it.id == "a" }.lastActiveAt)
        assertEquals(2, after.first { it.id == "b" }.lastActiveAt)
        assertEquals(tabs, touchBrowserTab(tabs, "nope", 5))
    }

    @Test
    fun snapshotsCarryPinAndStateKeyButNeverIncognito() {
        val tabs = listOf(
            tab("a", pinned = true).copy(stateKey = "k-a"),
            tab("secret", incognito = true).copy(stateKey = "k-s"),
        )
        val snapshots = snapshotsOf(tabs)
        assertEquals(1, snapshots.size)
        assertTrue(snapshots[0].pinned)
        assertEquals("k-a", snapshots[0].stateKey)
        val restored = restoredTabs(snapshots) { "new-$it" }
        assertEquals("new-0", restored[0].id)
        assertTrue(restored[0].pinned)
        assertEquals("k-a", restored[0].stateKey)
        assertFalse(restored[0].incognito)
    }

    @Test
    fun recentlyClosedDropsBlankTabsAndCapsTheStack() {
        var stack = emptyList<ClosedTab>()
        stack = pushClosedTab(stack, ClosedTab(TabSnapshot("", "", false, 100), 1))
        assertTrue(stack.isEmpty()) // a blank tab is not worth restoring
        repeat(15) { i ->
            stack = pushClosedTab(stack, ClosedTab(TabSnapshot("https://s$i.example/", "s$i", false, 100), i.toLong()))
        }
        assertEquals(MAX_CLOSED_TABS, stack.size)
        assertEquals("https://s14.example/", stack.first().snapshot.url) // newest first
        val (popped, rest) = popClosedTab(stack)
        assertEquals("https://s14.example/", popped!!.snapshot.url)
        assertEquals(MAX_CLOSED_TABS - 1, rest.size)
        val (nothing, still) = popClosedTab(emptyList())
        assertNull(nothing)
        assertTrue(still.isEmpty())
    }

    @Test
    fun memoryReleasePicksTheLeastRecentlyUsedUnprotected() {
        val live = listOf(
            LiveTab("visible", lastActiveAt = 10, protected = true),
            LiveTab("loading", lastActiveAt = 1, protected = true),
            LiveTab("recent", lastActiveAt = 9, protected = false),
            LiveTab("middle", lastActiveAt = 5, protected = false),
            LiveTab("stale", lastActiveAt = 2, protected = false),
        )
        assertEquals(listOf("stale"), webViewsToRelease(live, keepCount = 2))
        assertEquals(listOf("middle", "stale"), webViewsToRelease(live, keepCount = 1))
        assertTrue(webViewsToRelease(live, keepCount = 3).isEmpty())
        // Protected tabs are never released, however old.
        assertTrue(webViewsToRelease(live, keepCount = 0).none { it == "visible" || it == "loading" })
    }

    @Test
    fun groupingCollectsMultiTabSitesAndKeepsSingles() {
        val tabs = listOf(
            tab("p", url = "https://pinned.example/a", pinned = true),
            tab("y1", url = "https://www.youtube.com/watch?v=1"),
            tab("a1", url = "https://alone.example/"),
            tab("y2", url = "https://youtube.com/watch?v=2"),
            tab("blank", url = ""),
        )
        val groups = groupedTabs(tabs)
        // Pinned block first, then the youtube group, then the singles.
        assertEquals(3, groups.size)
        assertEquals(listOf("p"), groups[0].second.map { it.id })
        assertEquals("youtube.com", groups[1].first)
        assertEquals(listOf("y1", "y2"), groups[1].second.map { it.id })
        assertEquals(listOf("a1", "blank"), groups[2].second.map { it.id })
    }

    @Test
    fun groupKeysStripWwwAndIgnoreNonWeb() {
        assertEquals("example.com", tabGroupKey("https://www.example.com/page?x=1"))
        assertEquals("example.com", tabGroupKey("http://example.com/"))
        assertEquals("", tabGroupKey(""))
        assertEquals("", tabGroupKey("about:blank"))
        assertEquals("", tabGroupKey("not a url"))
    }
}
