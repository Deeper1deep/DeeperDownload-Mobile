package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterListLogicTest {

    @Test
    fun urlValidation() {
        assertEquals("https://example.com/list.txt", validateFilterListUrl("  https://example.com/list.txt  "))
        assertEquals("https://sub.example.co.uk/l.txt", validateFilterListUrl("https://sub.example.co.uk/l.txt"))
        assertNull(validateFilterListUrl("http://example.com/list.txt")) // https only
        assertNull(validateFilterListUrl("https://localhost/list.txt"))  // a dotted host is required
        assertNull(validateFilterListUrl("https://exa mple.com/list.txt"))
        assertNull(validateFilterListUrl("example.com/list.txt"))        // no scheme
        assertNull(validateFilterListUrl(""))
        assertNull(validateFilterListUrl("https://"))
    }

    @Test
    fun rowsSortSeedsThenBuiltinsThenCustoms() {
        val keys = listOf(
            filterListRowKey(isSeed = false, isCustom = true, name = "Zeta list"),
            filterListRowKey(isSeed = false, isCustom = false, name = "EasyPrivacy"),
            filterListRowKey(isSeed = true, isCustom = false, name = "Seed trackers"),
            filterListRowKey(isSeed = false, isCustom = false, name = "EasyList"),
            filterListRowKey(isSeed = false, isCustom = true, name = "alpha list"),
            filterListRowKey(isSeed = true, isCustom = false, name = "Seed ads"),
        )
        assertEquals(
            listOf("Seed ads", "Seed trackers", "EasyList", "EasyPrivacy", "alpha list", "Zeta list"),
            keys.sorted().map { it.name },
        )
    }

    @Test
    fun updateSummary() {
        val summary = summarizeUpdate(
            listOf(
                ListUpdateOutcome("EasyList", ok = true),
                ListUpdateOutcome("EasyPrivacy", ok = false),
                ListUpdateOutcome("Mine", ok = true),
            ),
        )
        assertEquals(2, summary.updatedCount)
        assertEquals(listOf("EasyPrivacy"), summary.failedNames)
        assertTrue(!summary.allOk)
        assertTrue(summarizeUpdate(listOf(ListUpdateOutcome("A", ok = true))).allOk)
        assertEquals(0, summarizeUpdate(emptyList()).updatedCount)
    }
}
