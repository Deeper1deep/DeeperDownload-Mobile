package com.deeper.download.core

import org.junit.Assert.*
import org.junit.Test

class SearchSuggestionsTest {
    private val hist = listOf(
        HistoryEntry("https://www.wikipedia.org/wiki/Cairo", "Cairo - Wikipedia", 30),
        HistoryEntry("https://news.example.com/a", "Example News", 20),
        HistoryEntry("https://github.com/Deeper1deep", "Deeper1deep on GitHub", 10),
    )
    private val marks = listOf(Bookmark("https://github.com/Deeper1deep", "My GitHub", 1))

    @Test fun bookmarkFirstAndNoDuplicates() {
        val r = addressSuggestions("github", hist, marks, emptyList())
        assertEquals(1, r.size)
        assertEquals(SuggestionKind.BOOKMARK, r[0].kind)
    }

    @Test fun visitedMatchesTitleAndAddress() {
        val r = addressSuggestions("cairo wiki", hist, marks, emptyList())
        assertEquals(listOf("https://www.wikipedia.org/wiki/Cairo"), r.map { it.url })
    }

    @Test fun searchHistoryAndOnlineAfterPages() {
        val r = addressSuggestions("exam", hist, marks, listOf("example domain", "other"), online = listOf("example.com", "exam"))
        assertEquals(listOf(SuggestionKind.VISITED, SuggestionKind.SEARCH_HISTORY, SuggestionKind.ONLINE), r.map { it.kind })
    }

    @Test fun emptyQueryShowsClipboardThenRecentSearches() {
        val r = addressSuggestions("", hist, marks, listOf("a", "b"), clipboard = " https://example.org/x ")
        assertEquals(SuggestionKind.CLIPBOARD, r[0].kind)
        assertEquals("https://example.org/x", r[0].url)
        assertEquals(listOf("a", "b"), r.drop(1).map { it.text })
    }

    @Test fun clipboardMustBeASingleWebLink() {
        assertNull(clipboardUrl("hello https://example.org"))
        assertNull(clipboardUrl("example.org"))
        assertNull(clipboardUrl("javascript:alert(1)"))
        assertNull(clipboardUrl("https://"))
        assertEquals("http://localhost:8080/a", clipboardUrl("http://localhost:8080/a"))
    }

    @Test fun limitIsApplied() {
        val many = (1..30).map { HistoryEntry("https://site$it.com", "site $it", it.toLong()) }
        assertEquals(8, addressSuggestions("site", many, emptyList(), emptyList()).size)
    }

    @Test fun searchTermsAreDeduplicatedAndCapped() {
        var l = emptyList<String>()
        l = addSearchTerm(l, "Cats"); l = addSearchTerm(l, "dogs"); l = addSearchTerm(l, "cats")
        assertEquals(listOf("cats", "dogs"), l)
        assertEquals(l, addSearchTerm(l, "   "))
        repeat(150) { l = addSearchTerm(l, "t$it") }
        assertEquals(MAX_SEARCH_HISTORY, l.size)
    }

    @Test fun engineSearchAndSuggestUrls() {
        assertEquals("https://duckduckgo.com/?q=a+b", searchUrlFor(SearchEngine.DUCKDUCKGO, "a b"))
        assertNull(suggestUrlFor(SearchEngine.ECOSIA, "x"))
        assertNull(suggestUrlFor(SearchEngine.GOOGLE, "  "))
        assertTrue(suggestUrlFor(SearchEngine.GOOGLE, "مرحبا")!!.endsWith("q=%D9%85%D8%B1%D8%AD%D8%A8%D8%A7"))
        assertEquals(SearchEngine.GOOGLE, searchEngineById("nope"))
        assertEquals(SearchEngine.BRAVE, searchEngineById("brave"))
    }

    @Test fun parsesSuggestionAnswers() {
        assertEquals(listOf("a", "b"), parseSuggestions("""["q",["a","b","a"," "]]"""))
        assertEquals(listOf("x"), parseSuggestions("""["q",[{"phrase":"x"}]]"""))
        assertEquals(emptyList<String>(), parseSuggestions("<html>"))
        assertEquals(emptyList<String>(), parseSuggestions("""{"a":1}"""))
    }

    @Test fun chosenEngineChangesWhatTypedTextBecomes() {
        val old = addressSearchBase
        try {
            addressSearchBase = SearchEngine.BING.searchBase
            assertEquals("https://www.bing.com/search?q=hello+world", resolveAddressInput("hello world"))
            assertEquals("https://example.com", resolveAddressInput("example.com"))
            assertTrue(isSearchInput("hello world"))
            assertFalse(isSearchInput("example.com"))
        } finally { addressSearchBase = old }
    }
}

class ReaderModeTest {
    private val article = ReaderArticle("T <x>", "By A", "<p>hello</p>", "en", false, 500)

    @Test fun rtlDetection() {
        assertTrue(isRtlText("هذا نص عربي طويل مع كلمة english"))
        assertFalse(isRtlText("plain english text with كلمة"))
        assertTrue(readerIsRtl("ar-EG", "", "x"))
        assertFalse(readerIsRtl("ar", "ltr", "x"))
        assertTrue(readerIsRtl("", "", "مرحبا بكم في الموقع"))
        assertFalse(readerIsRtl("en", "", "hello"))
    }

    @Test fun htmlUsesPrefsAndEscapesTitle() {
        val html = buildReaderHtml(article, ReaderPrefs(fontPercent = 150, lineSpacing = 2.0f, theme = ReaderTheme.DARK, serif = true), "https://www.site.com/a?x=1")
        assertTrue(html.contains("font-size:150%"))
        assertTrue(html.contains("line-height:2.0"))
        assertTrue(html.contains("#1e1f22"))
        assertTrue(html.contains("Georgia"))
        assertTrue(html.contains("T &lt;x&gt;"))
        assertTrue(html.contains("site.com"))
        assertFalse(html.contains("?x=1"))
        assertTrue(html.contains("dir=\"ltr\""))
        assertTrue(html.contains("default-src 'none'"))
    }

    @Test fun rtlArticleGetsRtlDirection() {
        val html = buildReaderHtml(article.copy(rtl = true, lang = "ar"), ReaderPrefs())
        assertTrue(html.contains("dir=\"rtl\"") && html.contains("lang=\"ar\""))
    }

    @Test fun prefsAreClamped() {
        val p = ReaderPrefs(fontPercent = 9999, lineSpacing = 0.1f).clamped()
        assertEquals(READER_MAX_FONT, p.fontPercent)
        assertEquals(READER_MIN_SPACING, p.lineSpacing, 0.001f)
        assertEquals(ReaderTheme.LIGHT, readerThemeById("zzz"))
    }

    @Test fun parsesJsResult() {
        val inner = org.json.JSONObject().put("title", "Hi").put("byline", "").put("html", "<p>x</p>")
            .put("lang", "ar").put("dir", "").put("sample", "مرحبا").put("textLength", 900).toString()
        val raw = org.json.JSONObject.quote(inner)
        val a = parseReaderResult(raw)!!
        assertEquals("Hi", a.title); assertTrue(a.rtl)
        assertNull(parseReaderResult("null"))
        assertNull(parseReaderResult(null))
        assertNull(parseReaderResult("\"not json\""))
        assertNull(parseReaderResult(org.json.JSONObject.quote(org.json.JSONObject().put("html", "<p>x</p>").put("textLength", 10).toString())))
    }
}

class TranslationTest {
    @Test fun urlRoundTrip() {
        val page = "https://example.com/a b?x=1&y=2"
        val t = translateUrl(page, "ar")
        assertTrue(t.startsWith("https://translate.google.com/translate?sl=auto&tl=ar"))
        assertTrue(isTranslatedUrl(t))
        assertEquals(page, originalUrlOfTranslated(t))
        assertFalse(canTranslate(t))
    }

    @Test fun canTranslateOnlyPublicWebPages() {
        assertTrue(canTranslate("https://example.com"))
        assertFalse(canTranslate("about:blank"))
        assertFalse(canTranslate("file:///sdcard/a.html"))
        assertFalse(canTranslate("http://192.168.1.5/admin"))
        assertFalse(canTranslate("http://localhost:3000"))
        assertFalse(canTranslate(null))
        assertTrue(isTranslatedUrl("https://example-com.translate.goog/a?_x_tr_sl=en"))
        assertNull(originalUrlOfTranslated("https://example-com.translate.goog/a"))
    }

    @Test fun languages() {
        assertEquals("ar", translateLanguageByCode("zz").code)
        assertEquals("fr", translateLanguageByCode("FR").code)
        assertEquals(TRANSLATE_LANGUAGES.size, TRANSLATE_LANGUAGES.map { it.code }.toSet().size)
    }
}

class OfflinePagesTest {
    private fun page(id: String, url: String, kind: OfflineKind = OfflineKind.ARCHIVE, bytes: Long = 10) =
        OfflinePage(id, url, "t", 1, kind, bytes)

    @Test fun idsAndFileNamesAreSafe() {
        assertTrue(isSafeOfflineId(newOfflineId(1_700_000_000_000L, 12345L)))
        assertFalse(isSafeOfflineId("../etc/passwd"))
        assertFalse(isSafeOfflineId("a/b"))
        assertFalse(isSafeOfflineId(""))
        assertEquals("abc123.mhtml", offlineFileName(page("abc123", "u")))
        assertEquals("abc123.html", offlineFileName(page("abc123", "u", OfflineKind.SNAPSHOT)))
        assertNull(offlineFileName(page("../x", "u")))
    }

    @Test fun addReplacesSameUrlAndKindOnly() {
        var l = listOf(page("aaaaaa", "u1"), page("bbbbbb", "u1", OfflineKind.SNAPSHOT))
        l = addOfflinePage(l, page("cccccc", "u1"))
        assertEquals(listOf("cccccc", "bbbbbb"), l.map { it.id })
        assertEquals(10L, offlineTotalBytes(listOf(page("dddddd", "u"), page("eeeeee", "v", bytes = -5))))
        assertEquals(listOf("bbbbbb"), removeOfflinePage(l, "cccccc").map { it.id })
    }

    @Test fun capDropsOldest() {
        var l = emptyList<OfflinePage>()
        repeat(MAX_OFFLINE_PAGES + 3) { l = addOfflinePage(l, page("id%05d".format(it), "u$it")) }
        assertEquals(MAX_OFFLINE_PAGES, l.size)
        val before = l
        val after = addOfflinePage(l, page("zzzzzz", "new"))
        assertEquals(listOf(before.last().id), droppedByAdd(before, after).map { it.id })
    }

    @Test fun indexRoundTripSkipsUnsafe() {
        val json = offlineIndexToJson(listOf(page("abc123", "https://a.com"), page("def456", "https://b.com", OfflineKind.SNAPSHOT, 77)))
        val back = parseOfflineIndex(json)
        assertEquals(2, back.size); assertEquals(OfflineKind.SNAPSHOT, back[1].kind); assertEquals(77L, back[1].bytes)
        val evil = org.json.JSONObject(json)
        evil.getJSONArray("pages").getJSONObject(0).put("id", "../../x")
        assertEquals(1, parseOfflineIndex(evil.toString()).size)
        assertEquals(0, parseOfflineIndex("garbage").size)
        assertEquals(0, parseOfflineIndex(null).size)
    }
}

class BrowserBackupTest {
    private val lib = BookmarkLibrary(
        listOf(BookmarkFolder("f1", "News"), BookmarkFolder("f2", "Tech", "f1")),
        listOf(
            FolderBookmark("https://a.com", "A", 5, null, 0),
            FolderBookmark("https://b.com", "B", 6, "f2", 0),
        ),
    )
    private val data = BrowserBackupData(
        createdAt = 99, library = lib, preferences = mapOf("reader_font" to "130", "engine" to "bing"),
        tabs = listOf(TabSnapshot("https://x.com", "X", true, 120), TabSnapshot("about:blank", "", false, 100)),
        activeTab = 0, reading = listOf(ReadingItem("https://r.com", "R", 3, true)),
    )

    @Test fun roundTripKeepsEverythingButNonWebTabs() {
        val ok = parseBackup(backupToJson(data)) as BackupParse.Ok
        assertEquals(lib, ok.data.library)
        assertEquals(mapOf("reader_font" to "130", "engine" to "bing"), ok.data.preferences)
        assertEquals(1, ok.data.tabs.size)
        assertEquals(120, ok.data.tabs[0].textZoom)
        assertEquals(data.reading, ok.data.reading)
    }

    @Test fun backupHasNoHistoryOrCookieFields() {
        val j = org.json.JSONObject(backupToJson(data))
        assertEquals(setOf("format", "version", "createdAt", "bookmarkFolders", "bookmarks", "preferences", "tabs", "activeTab", "reading"), j.keys().asSequence().toSet())
    }

    @Test fun badFilesAreRejected() {
        assertTrue(parseBackup("nope") is BackupParse.Bad)
        assertTrue(parseBackup("""{"format":"other"}""") is BackupParse.Bad)
        assertTrue(parseBackup("""{"format":"deeper-browser-backup","version":9}""") is BackupParse.Bad)
    }

    @Test fun encryptionRoundTripAndWrongPassphrase() {
        val plain = backupToJson(data)
        val enc = encryptBackup(plain, "pässword".toCharArray())
        assertFalse(enc.contains("a.com"))
        assertTrue(parseBackup(enc) is BackupParse.Encrypted)
        assertEquals(plain, decryptBackup(enc, "pässword".toCharArray()))
        assertNull(decryptBackup(enc, "wrong".toCharArray()))
        val tampered = org.json.JSONObject(enc)
        val d = tampered.getString("data"); tampered.put("data", (if (d[0] == '0') "1" else "0") + d.substring(1))
        assertNull(decryptBackup(tampered.toString(), "pässword".toCharArray()))
        assertNull(decryptBackup("junk", "x".toCharArray()))
    }

    @Test fun mergeIsIdempotentAndKeepsExisting() {
        val existing = BookmarkLibrary(listOf(BookmarkFolder("e1", "News")), listOf(FolderBookmark("https://old.com", "Old", 1, "e1", 0)))
        val (m1, n1) = mergeLibraries(existing, lib)
        assertEquals(2, n1)
        assertEquals(2, m1.folders.size) // "News" reused, "Tech" created under it
        val tech = m1.folders.first { it.name == "Tech" }
        assertEquals("e1", tech.parentId)
        assertTrue(m1.bookmarks.any { it.url == "https://b.com" && it.folderId == tech.id })
        assertTrue(m1.bookmarks.any { it.url == "https://old.com" })
        val (m2, n2) = mergeLibraries(m1, lib)
        assertEquals(0, n2); assertEquals(m1, m2)
    }

    @Test fun mergeReadingSkipsKnown() {
        val out = mergeReading(listOf(ReadingItem("https://a", "a", 1)), listOf(ReadingItem("https://a", "x", 2), ReadingItem("https://b", "b", 3)))
        assertEquals(listOf("https://b", "https://a"), out.map { it.url })
    }
}

class DiagnosticsExportTest {
    @Test fun urlsLoseTheirPathQueryAndCredentials() {
        assertEquals("https://example.com", redactUrl("https://user:pw@example.com/a/b?token=SECRET#frag"))
        assertEquals("https://example.com:8080", redactUrl("https://example.com:8080/x?y"))
        assertEquals("", redactUrl("garbage"))
        assertEquals("", redactUrl(null))
    }

    @Test fun reportListsSections() {
        val r = buildDiagnosticsReport(listOf(DiagSection("Engine", listOf("Version" to "1.2\n3"))), "now")
        assertTrue(r.contains("== Engine =="))
        assertTrue(r.contains("Version: 1.2 3"))
        assertTrue(r.contains("no passwords, cookies, tokens"))
    }
}
