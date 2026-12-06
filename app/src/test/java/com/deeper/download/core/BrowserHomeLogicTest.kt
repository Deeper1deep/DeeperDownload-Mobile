package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserHomeLogicTest {
    @Test
    fun securityDescribesTransportOnly() {
        assertEquals(SiteSecurity.ENCRYPTED, siteSecurity("https://example.com", false))
        assertEquals(SiteSecurity.NOT_ENCRYPTED, siteSecurity("http://example.com", false))
        assertEquals(SiteSecurity.CERTIFICATE_ERROR, siteSecurity("https://example.com", true))
        assertEquals(SiteSecurity.NONE, siteSecurity("", false))
    }

    @Test
    fun hostAndLetter() {
        assertEquals("example.com", siteHost("https://user@www.Example.com:8080/a?b#c"))
        assertNull(siteHost("just words"))
        assertEquals("Y", siteLetter("", "https://m.youtube.com"))
        assertEquals("?", siteLetter("", ""))
    }

    @Test
    fun shortcutAddressRules() {
        assertEquals("https://example.com", shortcutUrl(" example.com "))
        assertEquals("http://example.com/a", shortcutUrl("http://example.com/a"))
        assertNull(shortcutUrl("two words"))
        assertNull(shortcutUrl("javascript:alert(1)"))
        assertNull(shortcutUrl("file:///sdcard/a"))
        assertNull(shortcutUrl("localword"))
    }

    @Test
    fun shortcutsAddEditRemove() {
        val one = addShortcut(emptyList(), "a", "", "example.com")!!
        assertEquals("example.com", one.single().title)
        val edited = editShortcut(one, "a", "New", "example.org")!!
        assertEquals(Shortcut("a", "New", "https://example.org"), edited.single())
        assertNull(editShortcut(one, "a", "x", "bad address"))
        assertTrue(removeShortcut(edited, "a").isEmpty())
        val full = (1..MAX_SHORTCUTS).map { Shortcut("$it", "$it", "https://a.com") }
        assertNull(addShortcut(full, "n", "n", "b.com"))
    }

    @Test
    fun readingListMovesDuplicatesUp() {
        var list = addToReadingList(emptyList(), "https://a.com", "A", 1)
        list = addToReadingList(list, "https://b.com", "", 2)
        list = setRead(list, "https://a.com", true)
        list = addToReadingList(list, "https://a.com", "A2", 3)
        assertEquals(listOf("https://a.com", "https://b.com"), list.map { it.url })
        assertEquals(false, list.first().read)
        assertEquals("https://b.com", list[1].title)
        assertEquals(list, addToReadingList(list, "about:blank", "x", 4))
        assertEquals(1, removeFromReadingList(list, "https://a.com").size)
    }
}
