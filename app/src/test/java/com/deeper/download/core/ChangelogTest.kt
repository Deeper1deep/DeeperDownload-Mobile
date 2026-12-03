package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {

    private val sample = """
        [
          {"versionName": "0.2.0", "versionCode": 2, "date": "2026-12-10",
           "bullets": ["New thing"], "bulletsAr": ["شيء جديد"]},
          {"versionName": "0.1.0", "versionCode": 1, "date": "2026-12-03",
           "bullets": ["First release", "Fast downloads"], "bulletsAr": ["الإصدار الأول"]},
          {"versionName": "broken", "bullets": ["no code, skipped"]},
          "not an object"
        ]
    """.trimIndent()

    @Test
    fun parsesAndSortsNewestFirst() {
        val entries = parseChangelog(sample)
        assertEquals(2, entries.size)
        assertEquals("0.2.0", entries[0].versionName)
        assertEquals(2, entries[0].versionCode)
        assertEquals("2026-12-10", entries[0].date)
        assertEquals(listOf("First release", "Fast downloads"), entries[1].bulletsEn)
    }

    @Test
    fun malformedDocumentsYieldEmpty() {
        assertTrue(parseChangelog("").isEmpty())
        assertTrue(parseChangelog("not json").isEmpty())
        assertTrue(parseChangelog("{}").isEmpty())
        assertTrue(parseChangelog("[]").isEmpty())
    }

    @Test
    fun bulletsPickLanguageWithEnglishFallback() {
        val entries = parseChangelog(sample)
        assertEquals(listOf("شيء جديد"), entries[0].bullets(arabic = true))
        assertEquals(listOf("New thing"), entries[0].bullets(arabic = false))
        // An entry without Arabic bullets falls back to English.
        val enOnly = ChangelogEntry("1", 1, "", listOf("only"), emptyList())
        assertEquals(listOf("only"), enOnly.bullets(arabic = true))
    }

    @Test
    fun shouldShowOnlyAfterARealUpdate() {
        assertFalse(shouldShowWhatsNew(lastSeenVersionCode = 0, currentVersionCode = 1)) // first install
        assertFalse(shouldShowWhatsNew(lastSeenVersionCode = 0, currentVersionCode = 5)) // still never recorded
        assertFalse(shouldShowWhatsNew(lastSeenVersionCode = 3, currentVersionCode = 3)) // same version
        assertTrue(shouldShowWhatsNew(lastSeenVersionCode = 1, currentVersionCode = 2)) // an update
        assertTrue(shouldShowWhatsNew(lastSeenVersionCode = 2, currentVersionCode = 7)) // several versions later
        assertFalse(shouldShowWhatsNew(lastSeenVersionCode = 5, currentVersionCode = 4)) // a downgrade
    }

    @Test
    fun entryForVersionExactOrNewest() {
        val entries = parseChangelog(sample)
        assertEquals("0.1.0", entryForVersion(entries, 1)?.versionName)
        // Unlisted codes fall back to the newest entry.
        assertEquals("0.2.0", entryForVersion(entries, 99)?.versionName)
        assertNull(entryForVersion(emptyList(), 1))
    }
}
