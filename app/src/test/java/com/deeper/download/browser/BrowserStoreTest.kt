package com.deeper.download.browser

import com.deeper.download.core.Bookmark
import com.deeper.download.core.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
    fun concurrentSavesNeverTearAndTheLastSaveWins() {
        val file = tempFile()
        val store = BrowserStore(file)
        val states = (1..40).map { n ->
            listOf(HistoryEntry("https://site$n.com", "Site $n", n.toLong())) to
                listOf(Bookmark("https://site$n.com", "Site $n", n.toLong()))
        }
        val pool = Executors.newFixedThreadPool(8)
        val futures = states.map { (history, bookmarks) -> pool.submit { store.save(history, bookmarks) } }
        futures.forEach { it.get() }
        pool.shutdown()
        // Whatever won the race, the file must hold one complete submitted
        // state — never a mixture of two saves, never a torn file.
        assertTrue(store.load() in states)
        assertFalse(File(file.path + ".bad").exists())
        // And once the race is over, a final save is exactly what loads back.
        val finalHistory = listOf(HistoryEntry("https://final.com", "Final", 999))
        store.save(finalHistory, emptyList())
        assertEquals(finalHistory to emptyList<Bookmark>(), store.load())
    }

    @Test
    fun concurrentSavesAndLoadsStayValid() {
        val file = tempFile()
        val store = BrowserStore(file)
        store.save(listOf(HistoryEntry("https://a.com", "Ay", 1)), emptyList())
        val stop = AtomicBoolean(false)
        val pool = Executors.newFixedThreadPool(6)
        val writers = (1..3).map { w ->
            pool.submit {
                var n = 0
                while (!stop.get()) {
                    n++
                    store.save(listOf(HistoryEntry("https://w$w.com/$n", "W$w", n.toLong())), emptyList())
                }
            }
        }
        val readers = (1..3).map {
            pool.submit {
                while (!stop.get()) {
                    val (history, _) = store.load()
                    assertEquals(1, history.size)
                    assertTrue(history[0].url.startsWith("https://"))
                }
            }
        }
        Thread.sleep(1500)
        stop.set(true)
        (writers + readers).forEach { it.get() }
        pool.shutdown()
        assertFalse(File(file.path + ".bad").exists())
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
