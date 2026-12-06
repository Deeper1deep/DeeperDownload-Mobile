package com.deeper.download.core

/** The most tabs the browser keeps open at once; opening one more is refused. */
const val MAX_TABS = 20

/** Smallest and largest text zoom the browser offers, in percent. */
const val MIN_TEXT_ZOOM = 50
const val MAX_TEXT_ZOOM = 200

/** Keeps a chosen text zoom inside the offered range. */
fun clampTextZoom(percent: Int): Int = percent.coerceIn(MIN_TEXT_ZOOM, MAX_TEXT_ZOOM)

/**
 * One open browser tab, as pure state. The WebView itself lives in the
 * browser layer; this record is what the tab strip shows, what survives a
 * restart (for normal tabs), and what the rules below operate on.
 */
data class BrowserTabState(
    val id: String,
    val url: String = "",
    val title: String = "",
    val incognito: Boolean = false,
    val desktop: Boolean = false,
    val textZoom: Int = 100,
)

/**
 * Opens [tab] at the end of the list (new tabs open last). Returns null
 * when the tab limit is reached or a tab with the same id already exists —
 * the caller keeps the current list in that case.
 */
fun openBrowserTab(tabs: List<BrowserTabState>, tab: BrowserTabState): List<BrowserTabState>? {
    if (tabs.size >= MAX_TABS) return null
    if (tabs.any { it.id == tab.id }) return null
    return tabs + tab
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
 * Closes every tab at once. The browser is never left without a tab, so the
 * result is one fresh blank tab (id [blankId]), which is also the active one.
 */
fun closeAllBrowserTabs(blankId: String): Pair<List<BrowserTabState>, String> {
    val blank = BrowserTabState(id = blankId)
    return listOf(blank) to blank.id
}

/** Where the active tab sits in the list (0 when it is not there), for remembering it across restarts. */
fun activeTabIndex(tabs: List<BrowserTabState>, activeId: String): Int =
    tabs.indexOfFirst { it.id == activeId }.coerceAtLeast(0)

/** What one tab contributes to the saved session: everything except the incognito flag itself. */
data class TabSnapshot(
    val url: String,
    val title: String,
    val desktop: Boolean,
    val textZoom: Int,
)

/**
 * The session to save: the open tabs in their on-screen order, with
 * incognito tabs left out entirely — they are never persisted.
 */
fun snapshotsOf(tabs: List<BrowserTabState>): List<TabSnapshot> =
    tabs.filter { !it.incognito }.map { TabSnapshot(it.url, it.title, it.desktop, it.textZoom) }

/**
 * Rebuilds the tab list from a saved session, in the saved order, giving
 * each tab the fresh id from [idFor] (by position). Restored tabs are never
 * incognito.
 */
fun restoredTabs(snapshots: List<TabSnapshot>, idFor: (Int) -> String): List<BrowserTabState> =
    snapshots.mapIndexed { index, snapshot ->
        BrowserTabState(
            id = idFor(index),
            url = snapshot.url,
            title = snapshot.title,
            desktop = snapshot.desktop,
            textZoom = clampTextZoom(snapshot.textZoom),
        )
    }
