package com.deeper.download.browser

import com.deeper.download.core.ReadingItem
import com.deeper.download.core.Shortcut
import com.deeper.download.core.defaultShortcuts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file() = File(folder.root, "home.json")

    @Test
    fun missingFileGivesDefaults() {
        val data = HomeStore(file()).load()
        assertEquals(defaultShortcuts(), data.shortcuts)
        assertTrue(data.reading.isEmpty())
    }

    @Test
    fun roundTripKeepsEmptyShortcutList() {
        val data = HomeData(emptyList(), listOf(ReadingItem("https://a.com", "A", 5, true)))
        HomeStore(file()).save(data)
        assertEquals(data, HomeStore(file()).load())
        val more = data.copy(shortcuts = listOf(Shortcut("1", "x", "https://x.com")))
        HomeStore(file()).save(more)
        assertEquals(more, HomeStore(file()).load())
    }

    @Test
    fun brokenFileIsKeptAside() {
        file().writeText("not json")
        assertEquals(defaultShortcuts(), HomeStore(file()).load().shortcuts)
        assertTrue(File(file().path + ".bad").exists())
    }
}
