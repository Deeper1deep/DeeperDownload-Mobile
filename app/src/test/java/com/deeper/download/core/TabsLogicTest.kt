package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabsLogicTest {
    private fun tab(id: String) = Tab(id = id, url = "https://$id.com", title = "Tab $id")
    private val a = tab("a")
    private val b = tab("b")
    private val c = tab("c")

    @Test
    fun openOnEmptyAndAppend() {
        assertEquals(listOf(a), openTab(emptyList(), a))
        assertEquals(listOf(a, b), openTab(listOf(a), b))
        assertEquals(listOf(a, b, c), openTab(listOf(a, b), c))
    }

    @Test
    fun openWithDuplicateIdChangesNothing() {
        assertEquals(listOf(a, b), openTab(listOf(a, b), tab("a")))
    }

    @Test
    fun closeOnEmptyList() {
        val (tabs, active) = closeTab(emptyList(), activeTabId = null, tabIdToClose = "a")
        assertEquals(emptyList<Tab>(), tabs)
        assertNull(active)
    }

    @Test
    fun closingTheOnlyTabLeavesNothingActive() {
        val (tabs, active) = closeTab(listOf(a), activeTabId = "a", tabIdToClose = "a")
        assertEquals(emptyList<Tab>(), tabs)
        assertNull(active)
    }

    @Test
    fun closingTheActiveMiddleTabActivatesTheNextOne() {
        val (tabs, active) = closeTab(listOf(a, b, c), activeTabId = "b", tabIdToClose = "b")
        assertEquals(listOf(a, c), tabs)
        assertEquals("c", active)
    }

    @Test
    fun closingTheActiveFirstTabActivatesTheNewFirst() {
        val (tabs, active) = closeTab(listOf(a, b, c), activeTabId = "a", tabIdToClose = "a")
        assertEquals(listOf(b, c), tabs)
        assertEquals("b", active)
    }

    @Test
    fun closingTheActiveLastTabActivatesThePreviousOne() {
        val (tabs, active) = closeTab(listOf(a, b, c), activeTabId = "c", tabIdToClose = "c")
        assertEquals(listOf(a, b), tabs)
        assertEquals("b", active)
    }

    @Test
    fun closingAnInactiveTabKeepsTheActiveOne() {
        val (tabs, active) = closeTab(listOf(a, b, c), activeTabId = "c", tabIdToClose = "a")
        assertEquals(listOf(b, c), tabs)
        assertEquals("c", active)
    }

    @Test
    fun closingAnUnknownIdChangesNothing() {
        val (tabs, active) = closeTab(listOf(a, b), activeTabId = "a", tabIdToClose = "zzz")
        assertEquals(listOf(a, b), tabs)
        assertEquals("a", active)
    }

    @Test
    fun switchToAnExistingTab() {
        assertEquals("b", switchTab(listOf(a, b, c), activeTabId = "a", tabIdToSwitchTo = "b"))
        assertEquals("a", switchTab(listOf(a, b, c), activeTabId = "a", tabIdToSwitchTo = "a"))
    }

    @Test
    fun switchToAMissingTabKeepsTheCurrentOne() {
        assertEquals("a", switchTab(listOf(a, b), activeTabId = "a", tabIdToSwitchTo = "gone"))
    }

    @Test
    fun switchOnAnEmptyListIsNull() {
        assertNull(switchTab(emptyList(), activeTabId = null, tabIdToSwitchTo = "a"))
        assertNull(switchTab(emptyList(), activeTabId = "a", tabIdToSwitchTo = "a"))
    }

    @Test
    fun inputListsAreNotModified() {
        val tabs = listOf(a, b, c)
        openTab(tabs, tab("d"))
        closeTab(tabs, activeTabId = "a", tabIdToClose = "a")
        assertEquals(listOf(a, b, c), tabs)
    }
}
