package com.deeper.download.core

/**
 * One browser tab, reduced to what tab bookkeeping needs. Which tab is active is
 * tracked as a separate tab id by the caller (in the tabs design of
 * `docs/SPEC_browser_tabs_history.md`, the view model owns the tab list and the
 * active id), so these functions take and return plain values and never modify
 * a list in place.
 */
data class Tab(val id: String, val url: String, val title: String)

/**
 * Opens [tab] by appending it at the end of [tabs] (new tabs open last, as in
 * most browsers). Tab ids must be unique: if a tab with the same id already
 * exists, the list is returned unchanged.
 */
fun openTab(tabs: List<Tab>, tab: Tab): List<Tab> {
    if (tabs.any { it.id == tab.id }) return tabs
    return tabs + tab
}

/**
 * Closes the tab with id [tabIdToClose] and returns the new tab list together
 * with the id of the tab that should be active afterwards:
 *
 * - Closing a tab that is not active keeps the current active tab.
 * - Closing the active tab activates its neighbour: the tab that slides into
 *   its place (the one after it), or — when the closed tab was the last one —
 *   the tab before it.
 * - Closing the only tab leaves an empty list and a null active id.
 * - Closing an id that is not in the list changes nothing.
 */
fun closeTab(tabs: List<Tab>, activeTabId: String?, tabIdToClose: String): Pair<List<Tab>, String?> {
    val index = tabs.indexOfFirst { it.id == tabIdToClose }
    if (index < 0) return tabs to activeTabId
    val remaining = tabs.filterNot { it.id == tabIdToClose }
    if (remaining.isEmpty()) return remaining to null
    if (tabIdToClose != activeTabId) return remaining to activeTabId
    val neighbour = remaining.getOrNull(index) ?: remaining.last()
    return remaining to neighbour.id
}

/**
 * The active id after asking to switch to [tabIdToSwitchTo]: that tab's id when
 * it exists, otherwise the current active id is kept (a switch to a tab that is
 * already gone — closed in the meantime — must not blank the browser). On an
 * empty list the result is always null.
 */
fun switchTab(tabs: List<Tab>, activeTabId: String?, tabIdToSwitchTo: String): String? {
    if (tabs.isEmpty()) return null
    return if (tabs.any { it.id == tabIdToSwitchTo }) tabIdToSwitchTo else activeTabId
}
