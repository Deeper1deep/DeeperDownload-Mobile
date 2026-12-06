package com.deeper.download.core

/** The most tabs the browser keeps open at once; opening one more is refused. */
const val MAX_TABS = 20

/** The most recently closed tabs the browser can bring back. */
const val MAX_CLOSED_TABS = 10

/** Smallest and largest text zoom the browser offers, in percent. */
const val MIN_TEXT_ZOOM = 50
const val MAX_TEXT_ZOOM = 200

/** Keeps a chosen text zoom inside the offered range. */
fun clampTextZoom(percent: Int): Int = percent.coerceIn(MIN_TEXT_ZOOM, MAX_TEXT_ZOOM)

/**
 * One open browser tab, as pure state. The WebView itself lives in the
 * browser layer; this record is what the tab strip shows, what survives a
 * restart (for normal tabs), and what the rules below operate on.
 *
 * [pinned] tabs sit at the front and survive the "close others" and
 * "close to the right" bulk actions. [lastActiveAt] (epoch millis, 0 =
 * never shown) drives the LRU memory manager. [stateKey] names the saved
 * WebView state on disk (empty = none); it is what lets a released or
 * restarted tab come back with its scroll position and form data.
 */
data class BrowserTabState(
    val id: String,
    val url: String = "",
    val title: String = "",
    val incognito: Boolean = false,
    val desktop: Boolean = false,
    val textZoom: Int = 100,
    val pinned: Boolean = false,
    val lastActiveAt: Long = 0,
    val stateKey: String = "",
)

/**
 * Opens [tab]. Pinned tabs join after the last pinned tab, unpinned tabs
 * at the end, so the pinned block always stays at the front. Returns null
 * when the tab limit is reached or a tab with the same id already exists —
 * the caller keeps the current list in that case.
 */
fun openBrowserTab(tabs: List<BrowserTabState>, tab: BrowserTabState): List<BrowserTabState>? {
    if (tabs.size >= MAX_TABS) return null
    if (tabs.any { it.id == tab.id }) return null
    if (!tab.pinned) return tabs + tab
    val index = tabs.indexOfLast { it.pinned } + 1
    return tabs.subList(0, index) + tab + tabs.subList(index, tabs.size)
}

/**
 * Closes the tab [closeId] and returns the new list with the id that should
 * be active afterwards, with the same neighbour rule as the simpler tab
 * bookkeeping in TabsLogic.kt: closing an inactive tab keeps the active
 * one; closing the active tab activates the tab that slides into its place
 * (or the one before it, at the end of the list).
 *
 * Closing the **last** tab opens a fresh blank tab instead (id [blankId]):
 * the browser is never left with no tab at all.
 */
fun closeBrowserTab(
    tabs: List<BrowserTabState>,
    activeId: String,
    closeId: String,
    blankId: String,
): Pair<List<BrowserTabState>, String> {
    val index = tabs.indexOfFirst { it.id == closeId }
    if (index < 0) return tabs to activeId
    val remaining = tabs.filterNot { it.id == closeId }
    if (remaining.isEmpty()) {
        val blank = BrowserTabState(id = blankId)
        return listOf(blank) to blank.id
    }
    if (closeId != activeId) return remaining to activeId
    val neighbour = remaining.getOrNull(index) ?: remaining.last()
    return remaining to neighbour.id
}

/**
 * Closes every tab except [keepId] and the pinned ones (a pinned tab is a
 * tab the user asked to keep). Returns the new list and the closed ids, so
 * the caller can destroy their WebViews. [keepId] stays active.
 */
fun closeOtherBrowserTabs(
    tabs: List<BrowserTabState>,
    keepId: String,
): Pair<List<BrowserTabState>, List<String>> {
    if (tabs.none { it.id == keepId }) return tabs to emptyList()
    val closed = tabs.filter { it.id != keepId && !it.pinned }.map { it.id }
    return tabs.filter { it.id == keepId || it.pinned } to closed
}

/**
 * Closes the tabs after [fromId] on screen, except pinned ones. Returns
 * the new list and the closed ids. The active tab is untouched unless it
 * sat after [fromId] and was not pinned, in which case [fromId] becomes
 * active (the caller passes the current active id and gets the next one).
 */
fun closeBrowserTabsToRight(
    tabs: List<BrowserTabState>,
    activeId: String,
    fromId: String,
): Triple<List<BrowserTabState>, List<String>, String> {
    val index = tabs.indexOfFirst { it.id == fromId }
    if (index < 0) return Triple(tabs, emptyList(), activeId)
    val closing = tabs.drop(index + 1).filter { !it.pinned }
    val remaining = tabs - closing.toSet()
    val nextActive = if (remaining.any { it.id == activeId }) activeId else fromId
    return Triple(remaining, closing.map { it.id }, nextActive)
}

/**
 * Pins or unpins a tab and keeps the pinned block at the front: a newly
 * pinned tab moves after the last pinned tab, an unpinned tab moves after
 * it (before the first unpinned one). Unknown id: no change.
 */
fun pinBrowserTab(tabs: List<BrowserTabState>, tabId: String, pin: Boolean): List<BrowserTabState> {
    val index = tabs.indexOfFirst { it.id == tabId }
    if (index < 0) return tabs
    val tab = tabs[index]
    if (tab.pinned == pin) return tabs
    val without = tabs.toMutableList().also { it.removeAt(index) }
    val insertAt = without.indexOfLast { it.pinned } + 1
    without.add(if (pin) insertAt else insertAt, tab.copy(pinned = pin))
    return without
}

/**
 * Moves [tabId] to [targetIndex] (its place on screen). Out-of-range
 * targets are clamped; an unknown id or a no-op move returns the list
 * unchanged. Pinned tabs stay inside the pinned block and unpinned tabs
 * stay outside it: a drag cannot silently pin or unpin a tab.
 */
fun moveBrowserTab(tabs: List<BrowserTabState>, tabId: String, targetIndex: Int): List<BrowserTabState> {
    val from = tabs.indexOfFirst { it.id == tabId }
    if (from < 0) return tabs
    val tab = tabs[from]
    val pinnedCount = tabs.count { it.pinned }
    val (low, high) = if (tab.pinned) 0 to (pinnedCount - 1) else pinnedCount to (tabs.size - 1)
    val to = targetIndex.coerceIn(low, high)
    if (to == from) return tabs
    val mutable = tabs.toMutableList()
    mutable.removeAt(from)
    mutable.add(to, tab)
    return mutable
}

/** Marks [tabId] as just shown (epoch millis [now]); the LRU memory manager releases the oldest background tab first. */
fun touchBrowserTab(tabs: List<BrowserTabState>, tabId: String, now: Long): List<BrowserTabState> {
    val index = tabs.indexOfFirst { it.id == tabId }
    if (index < 0) return tabs
    return tabs.toMutableList().also { it[index] = it[index].copy(lastActiveAt = now) }
}

/** Where the active tab sits in the list (0 when it is not there), for remembering it across restarts. */
fun activeTabIndex(tabs: List<BrowserTabState>, activeId: String): Int =
    tabs.indexOfFirst { it.id == activeId }.coerceAtLeast(0)

/** What one tab contributes to the saved session: everything except the incognito flag itself and the live activity stamp. */
data class TabSnapshot(
    val url: String,
    val title: String,
    val desktop: Boolean,
    val textZoom: Int,
    val pinned: Boolean = false,
    val stateKey: String = "",
)

/**
 * The session to save: the open tabs in their on-screen order, with
 * incognito tabs left out entirely — they are never persisted.
 */
fun snapshotsOf(tabs: List<BrowserTabState>): List<TabSnapshot> =
    tabs.filter { !it.incognito }.map {
        TabSnapshot(it.url, it.title, it.desktop, it.textZoom, it.pinned, it.stateKey)
    }

/**
 * Rebuilds the tab list from a saved session, in the saved order, giving
 * each tab the fresh id from [idFor] (by position). Restored tabs are never
 * incognito; their saved state key lets the browser layer reload the
 * WebView state that belongs to them.
 */
fun restoredTabs(snapshots: List<TabSnapshot>, idFor: (Int) -> String): List<BrowserTabState> =
    snapshots.mapIndexed { index, snapshot ->
        BrowserTabState(
            id = idFor(index),
            url = snapshot.url,
            title = snapshot.title,
            desktop = snapshot.desktop,
            textZoom = clampTextZoom(snapshot.textZoom),
            pinned = snapshot.pinned,
            stateKey = snapshot.stateKey,
        )
    }

// ---- Recently closed tabs ----

/** One closed tab that can be brought back: its snapshot plus when it was closed. */
data class ClosedTab(val snapshot: TabSnapshot, val closedAt: Long)

/**
 * Pushes a closed tab onto the recently-closed stack (newest first),
 * capped at [MAX_CLOSED_TABS]. Incognito tabs must never be offered here;
 * the caller checks that. A blank tab (never navigated) is not worth
 * restoring and is dropped.
 */
fun pushClosedTab(stack: List<ClosedTab>, tab: ClosedTab): List<ClosedTab> {
    if (tab.snapshot.url.isBlank()) return stack
    return (listOf(tab) + stack).take(MAX_CLOSED_TABS)
}

/** Pops the most recent closed tab: it and the remaining stack; null when empty. */
fun popClosedTab(stack: List<ClosedTab>): Pair<ClosedTab?, List<ClosedTab>> =
    if (stack.isEmpty()) null to stack else stack.first() to stack.drop(1)

// ---- Tab memory manager (LRU) ----

/**
 * One tab with a live WebView, as the memory manager sees it. [protected]
 * tabs are never released: the visible tab, a tab still loading, a tab in
 * fullscreen, and a tab whose renderer is already gone (nothing to win).
 */
data class LiveTab(
    val id: String,
    val lastActiveAt: Long,
    val protected: Boolean,
)

/**
 * The WebViews to release so at most [keepCount] unprotected ones stay
 * alive: the least recently used beyond that count. Protected tabs never
 * appear in the result. [keepCount] counts *unprotected* survivors; the
 * visible tab is expected to be protected, so it never consumes a slot.
 */
fun webViewsToRelease(live: List<LiveTab>, keepCount: Int): List<String> {
    val candidates = live.filter { !it.protected }.sortedByDescending { it.lastActiveAt }
    if (candidates.size <= keepCount) return emptyList()
    return candidates.drop(keepCount).map { it.id }
}

// ---- Grouping for the switcher ----

/**
 * The group a tab belongs to in the switcher: its site's registered name
 * (host without a leading `www.`), or "" for blank and non-web tabs.
 */
fun tabGroupKey(url: String): String {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return ""
    val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
    return host.removePrefix("www.").lowercase()
}

/**
 * Orders the tabs for the switcher with single-site groups: tabs that
 * share a site (2 or more) sit together under that site's name, first
 * group position decided by its first tab; lone tabs keep their relative
 * order after the groups. Pinned tabs are not grouped (they are already
 * a visible block of their own).
 */
fun groupedTabs(tabs: List<BrowserTabState>): List<Pair<String, List<BrowserTabState>>> {
    val (pinned, rest) = tabs.partition { it.pinned }
    val bySite = rest.groupBy { tabGroupKey(it.url) }
    val groups = mutableListOf<Pair<String, List<BrowserTabState>>>()
    val seen = mutableSetOf<String>()
    // Groups first, in order of first appearance; only real multi-tab groups.
    for (tab in rest) {
        val key = tabGroupKey(tab.url)
        if (key.isEmpty() || key in seen) continue
        val members = bySite[key].orEmpty()
        if (members.size >= 2) {
            groups += key to members
            seen += key
        }
    }
    val groupedIds = groups.flatMap { it.second }.map { it.id }.toSet()
    val singles = rest.filter { it.id !in groupedIds }
    val result = mutableListOf<Pair<String, List<BrowserTabState>>>()
    if (pinned.isNotEmpty()) result += "" to pinned
    result += groups
    if (singles.isNotEmpty()) result += "" to singles
    return result
}
