package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetscapeBookmarksTest {

    private val sample = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
        <TITLE>Bookmarks</TITLE>
        <H1>Bookmarks</H1>
        <DL><p>
            <DT><H3 ADD_DATE="1700000000">Work</H3>
            <DL><p>
                <DT><A HREF="https://a.com" ADD_DATE="1700000100">Ay &amp; Bee</A>
                <DT><H3>Docs</H3>
                <DL><p>
                    <DT><A HREF="https://c.com" ADD_DATE="1700000200">موقع عربي</A>
                </DL><p>
            </DL><p>
            <DT><A HREF="https://root.example.com">Root &lt;one&gt;</A>
            <DT><A HREF='https://single.example.com' ADD_DATE="1700000300">Single &#39;quoted&#39;</A>
            <DT><A>No href, skipped</A>
        </DL><p>
    """.trimIndent()

    @Test
    fun parsesNestedFoldersEntitiesAndMissingAttributes() {
        val parsed = parseNetscapeBookmarks(sample)
        assertEquals(4, parsed.bookmarks.size)

        val ay = parsed.bookmarks[0]
        assertEquals("https://a.com", ay.url)
        assertEquals("Ay & Bee", ay.title)
        assertEquals(1700000100L, ay.addDateSec)
        assertEquals(listOf("Work"), ay.folderPath)

        val arabic = parsed.bookmarks[1]
        assertEquals("موقع عربي", arabic.title)
        assertEquals(listOf("Work", "Docs"), arabic.folderPath)

        val root = parsed.bookmarks[2]
        assertEquals("Root <one>", root.title)
        assertEquals(null, root.addDateSec) // missing ADD_DATE tolerated
        assertTrue(root.folderPath.isEmpty())

        val single = parsed.bookmarks[3]
        assertEquals("https://single.example.com", single.url)
        assertEquals("Single 'quoted'", single.title)

        assertTrue(parsed.folderPaths.contains(listOf("Work")))
        assertTrue(parsed.folderPaths.contains(listOf("Work", "Docs")))
    }

    @Test
    fun writeThenParseRoundTrips() {
        var lib = BookmarkLibrary()
        lib = lib.createFolder("f1", "Work & Play", null)!!
        lib = lib.createFolder("f2", "مجلد", "f1")!!
        lib = lib.addBookmark(FolderBookmark("https://a.com/?x=1&y=2", "Ay \"quoted\"", 1700000100000))!!
        lib = lib.addBookmark(FolderBookmark("https://c.com", "Cee", 1700000200000, folderId = "f2"))!!

        val text = writeNetscapeBookmarks(lib)
        assertTrue(text.startsWith("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))
        assertTrue(text.contains("Work &amp; Play"))
        assertTrue(text.contains("Ay &quot;quoted&quot;"))

        val back = parseNetscapeBookmarks(text)
        assertEquals(2, back.bookmarks.size)
        val nested = back.bookmarks.first { it.url == "https://c.com" }
        assertEquals(listOf("Work & Play", "مجلد"), nested.folderPath)
        assertEquals(1700000200L, nested.addDateSec)
        val rootOne = back.bookmarks.first { it.url.startsWith("https://a.com") }
        assertEquals("Ay \"quoted\"", rootOne.title)
        assertTrue(rootOne.folderPath.isEmpty())
    }

    @Test
    fun mergeSkipsDuplicatesAndCreatesFolders() {
        var counter = 0
        val parsed = parseNetscapeBookmarks(sample)
        val (merged, stats) = mergeNetscapeImport(BookmarkLibrary(), parsed) { "new-${counter++}" }
        assertEquals(4, stats.added)
        assertEquals(0, stats.skippedDuplicates)
        assertEquals(2, stats.foldersCreated)
        assertEquals(listOf("Work", "Docs"), merged.folderPath(merged.folders.first { it.name == "Docs" }.id).map { it.name })

        // Importing the same file again adds nothing.
        val (again, stats2) = mergeNetscapeImport(merged, parsed) { "new-${counter++}" }
        assertEquals(0, stats2.added)
        assertEquals(4, stats2.skippedDuplicates)
        assertEquals(merged.bookmarks.size, again.bookmarks.size)
    }

    @Test
    fun hugeFileParses() {
        val sb = StringBuilder("<DL><p>\n")
        repeat(5000) { i -> sb.append("<DT><A HREF=\"https://s$i.example.com\">Site $i</A>\n") }
        sb.append("</DL><p>\n")
        val parsed = parseNetscapeBookmarks(sb.toString())
        assertEquals(5000, parsed.bookmarks.size)
        assertEquals("Site 4999", parsed.bookmarks.last().title)
    }

    @Test
    fun entityDecoding() {
        assertEquals("a & b <c> \"d\" 'e' A", decodeHtmlEntities("a &amp; b &lt;c&gt; &quot;d&quot; &apos;e&apos; &#65;"))
        assertEquals("&unknown;", decodeHtmlEntities("&unknown;"))
    }
}
