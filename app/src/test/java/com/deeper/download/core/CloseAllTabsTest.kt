package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CloseAllTabsTest {
    @Test
    fun closeAllLeavesOneBlankActiveTab() {
        val (tabs, active) = closeAllBrowserTabs("fresh")
        assertEquals(1, tabs.size)
        assertEquals("fresh", tabs.single().id)
        assertEquals("fresh", active)
        assertEquals("", tabs.single().url)
        assertFalse(tabs.single().incognito)
    }
}
