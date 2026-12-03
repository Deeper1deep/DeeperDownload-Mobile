package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkFoldersTest {

    private fun library(): BookmarkLibrary {
        var lib = BookmarkLibrary()
        lib = lib.createFolder("work", "Work", null)!!
        lib = lib.createFolder("docs", "Docs", "work")!!
        lib = lib.createFolder("fun", "Fun", null)!!
        lib = lib.addBookmark(FolderBookmark("https://a.com", "Ay", 100))!!
        lib = lib.addBookmark(FolderBookmark("https://b.com", "Bee", 200, folderId = "work"))!!
        lib = lib.addBookmark(FolderBookmark("https://c.com", "Cee", 300, folderId = "docs"))!!
        return lib
    }

    @Test
    fun createFolderValidation() {
        val lib = BookmarkLibrary()
        assertNull(lib.createFolder("x", "  ", null))
        assertNull(lib.createFolder("x", "Ok", "missing-parent"))
        assertNull(library().createFolder("work", "Duplicate id", null))
        assertEquals(listOf("Fun", "Work"), library().childFolders(null).map { it.name })
        assertEquals(listOf("Docs"), library().childFolders("work").map { it.name })
    }

    @Test
    fun folderPathAndDescendants() {
        val lib = library()
        assertEquals(listOf("Work", "Docs"), lib.folderPath("docs").map { it.name })
        assertEquals(setOf("work", "docs"), lib.descendantFolderIds("work"))
        assertTrue(lib.folderPath(null).isEmpty())
    }

    @Test
    fun moveFolderCycleProtection() {
        val lib = library()
        assertNull(lib.moveFolder("work", "docs")) // into its own child
        assertNull(lib.moveFolder("work", "work")) // into itself
        assertNull(lib.moveFolder("work", "nope"))
        val moved = lib.moveFolder("docs", null)!!
        assertEquals(listOf("Docs", "Fun", "Work"), moved.childFolders(null).map { it.name })
    }

    @Test
    fun deleteFolderBothWays() {
        val lib = library()
        val moved = lib.deleteFolder("work", moveContentsToRoot = true)
        assertEquals(listOf("Docs", "Fun"), moved.childFolders(null).map { it.name }) // Docs moved up
        assertTrue(moved.bookmarksIn(null).any { it.url == "https://b.com" })          // bookmark to root
        assertTrue(moved.bookmarksIn("docs").any { it.url == "https://c.com" })        // subtree kept

        val deleted = lib.deleteFolder("work", moveContentsToRoot = false)
        assertEquals(listOf("Fun"), deleted.childFolders(null).map { it.name })
        assertEquals(listOf("https://a.com"), deleted.bookmarks.map { it.url })        // subtree bookmarks gone
    }

    @Test
    fun duplicatesArePerFolder() {
        val lib = library()
        assertNull(lib.addBookmark(FolderBookmark("https://a.com", "Again", 400)))            // same URL, same (root) folder
        val withWorkCopy = lib.addBookmark(FolderBookmark("https://a.com", "Ay at work", 400, folderId = "work"))
        assertTrue(withWorkCopy != null)                                                      // same URL, other folder: fine
        assertNull(withWorkCopy!!.moveBookmark("https://a.com", null, "work"))                // target already holds it
        assertTrue(lib.moveBookmark("https://b.com", "work", null) != null)                   // no clash: moves fine
    }

    @Test
    fun moveAndEditBookmark() {
        val lib = library()
        val moved = lib.moveBookmark("https://c.com", "docs", "fun")!!
        assertTrue(moved.bookmarksIn("fun").any { it.url == "https://c.com" })
        val edited = lib.editBookmark(null, "https://a.com", "Ay renamed", "https://a.com/new")!!
        assertEquals("Ay renamed", edited.bookmarks.first { it.url == "https://a.com/new" }.title)
        assertNull(lib.editBookmark(null, "https://a.com", "X", ""))                            // empty URL refused
        val rootBee = lib.addBookmark(FolderBookmark("https://b.com", "Bee at root", 400))!!
        assertNull(rootBee.editBookmark(null, "https://a.com", "X", "https://b.com"))            // would duplicate in root
    }

    @Test
    fun sorting() {
        val items = listOf(
            FolderBookmark("https://z.com", "Zulu", 100, order = 2),
            FolderBookmark("https://a.com", "alpha", 300, order = 1),
            FolderBookmark("https://m.com", "Mike", 200, order = 0),
        )
        assertEquals(listOf("Mike", "alpha", "Zulu"), sortFolderBookmarks(items, BookmarkSort.MANUAL).map { it.title })
        assertEquals(listOf("alpha", "Mike", "Zulu"), sortFolderBookmarks(items, BookmarkSort.NAME).map { it.title })
        assertEquals(listOf("alpha", "Mike", "Zulu"), sortFolderBookmarks(items, BookmarkSort.DATE).map { it.title })
    }

    @Test
    fun flatRoundTrip() {
        val flat = listOf(Bookmark("https://a.com", "Ay", 100), Bookmark("https://b.com", "Bee", 200))
        val lib = libraryFromFlat(flat)
        assertTrue(lib.folders.isEmpty())
        assertEquals(flat.sortedByDescending { it.addedAt }, lib.toFlatBookmarks())
        assertEquals(setOf("https://a.com", "https://b.com"), lib.bookmarks.map { it.url }.toSet())
    }
}
