package com.deeper.download.browser

import com.deeper.download.core.Bookmark
import com.deeper.download.core.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BrowserStoreTest {
    private fun tempFile(): File {
        val dir = Files.createTempDirectory("browser-store-test").toFile()
        return File(dir, "browser_data.json")
    }

    @Test
    fun missingFileLoadsEmpty() {
        val (history, bookmarks) = BrowserStore(tempFile()).load()
        assertTrue(history.isEmpty())
        assertTrue(bookmarks.isEmpty())
    }

    @Test
    fun roundTripKeepsEverything() {
        val file = tempFile()
        val history = listOf(
            HistoryEntry("https://b.com", "Bee", 200),
            HistoryEntry("https://a.com", "Ay", 100),
        )
        val bookmarks = listOf(Bookmark("https://a.com", "Ay", 300))
        BrowserStore(file).save(history, bookmarks)
        val (loadedHistory, loadedBookmarks) = BrowserStore(file).load()
        assertEquals(history, loadedHistory)
        assertEquals(bookmarks, loadedBookmarks)
    }

    @Test
    fun roundTripWithEmptyLists() {
        val file = tempFile()
        BrowserStore(file).save(emptyList(), emptyList())
        val (history, bookmarks) = BrowserStore(file).load()
        assertTrue(history.isEmpty())
        assertTrue(bookmarks.isEmpty())
    }

    @Test
    fun corruptFileLoadsEmptyAndIsKeptAside() {
        val file = tempFile()
        file.writeText("{ this is not json")
        val (history, bookmarks) = BrowserStore(file).load()
        assertTrue(history.isEmpty())
        assertTrue(bookmarks.isEmpty())
        assertTrue(File(file.path + ".bad").exists())
    }

    @Test
    fun brokenEntriesAreSkippedNotFatal() {
        val file = tempFile()
        file.writeText(
            """{"history":[{"url":"https://a.com","title":"Ay","visitedAt":100},{"title":"no url"}],""" +
                """"bookmarks":[{"url":"https://b.com","title":"Bee","addedAt":50}]}""",
        )
        val (history, bookmarks) = BrowserStore(file).load()
        assertEquals(listOf(HistoryEntry("https://a.com", "Ay", 100)), history)
        assertEquals(listOf(Bookmark("https://b.com", "Bee", 50)), bookmarks)
    }

    @Test
    fun savingTwiceKeepsTheLatest() {
        val file = tempFile()
        val store = BrowserStore(file)
        store.save(listOf(HistoryEntry("https://a.com", "Ay", 100)), emptyList())
        store.save(emptyList(), listOf(Bookmark("https://b.com", "Bee", 50)))
        val (history, bookmarks) = store.load()
        assertTrue(history.isEmpty())
        assertEquals(listOf(Bookmark("https://b.com", "Bee", 50)), bookmarks)
    }
}
