package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkLogicTest {
    private fun mark(url: String, at: Long, title: String = "t-$url") =
        Bookmark(url = url, title = title, addedAt = at)

    @Test
    fun addToEmptyList() {
        val b = mark("https://a.com", at = 100)
        assertEquals(listOf(b), addBookmark(emptyList(), b))
    }

    @Test
    fun addGoesFirstNewestFirst() {
        val existing = listOf(mark("https://b.com", at = 90), mark("https://a.com", at = 80))
        val b = mark("https://c.com", at = 100)
        assertEquals(listOf(b) + existing, addBookmark(existing, b))
    }

    @Test
    fun addDuplicateUrlChangesNothing() {
        val existing = listOf(mark("https://b.com", at = 90), mark("https://a.com", at = 80))
        // Even with a newer time and a different title, a URL is bookmarked once.
        val again = mark("https://a.com", at = 100, title = "another title")
        assertEquals(existing, addBookmark(existing, again))
    }

    @Test
    fun removeExistingAndAbsent() {
        val existing = listOf(mark("https://b.com", at = 90), mark("https://a.com", at = 80))
        assertEquals(listOf(existing[0]), removeBookmark(existing, "https://a.com"))
        assertEquals(existing, removeBookmark(existing, "https://missing.com"))
        assertEquals(emptyList<Bookmark>(), removeBookmark(emptyList(), "https://a.com"))
    }

    @Test
    fun isBookmarkedChecksByUrl() {
        val existing = listOf(mark("https://a.com", at = 80))
        assertTrue(isBookmarked(existing, "https://a.com"))
        assertFalse(isBookmarked(existing, "https://b.com"))
        assertFalse(isBookmarked(emptyList(), "https://a.com"))
    }

    @Test
    fun toggleAddsThenRemoves() {
        val b = mark("https://a.com", at = 100)
        val added = toggleBookmark(emptyList(), b)
        assertEquals(listOf(b), added)
        assertEquals(emptyList<Bookmark>(), toggleBookmark(added, b))
        // Toggling a different URL leaves the first one alone.
        val other = mark("https://b.com", at = 110)
        assertEquals(listOf(other, b), toggleBookmark(added, other))
    }

    @Test
    fun inputListsAreNotModified() {
        val existing = listOf(mark("https://a.com", at = 80))
        addBookmark(existing, mark("https://b.com", at = 100))
        removeBookmark(existing, "https://a.com")
        assertEquals(listOf(mark("https://a.com", at = 80)), existing)
    }
}
