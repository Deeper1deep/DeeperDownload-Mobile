package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressInputTest {
    private val search = "https://www.google.com/search?q="

    @Test
    fun fullLinksAreKeptAsTyped() {
        assertEquals("https://example.com/video.mp4", resolveAddressInput("https://example.com/video.mp4"))
        assertEquals("http://example.com/page", resolveAddressInput("http://example.com/page"))
        assertEquals("HTTPS://example.com/News", resolveAddressInput("HTTPS://example.com/News"))
        assertEquals("https://example.com/a", resolveAddressInput("  https://example.com/a  "))
    }

    @Test
    fun bareDomainsGetHttps() {
        assertEquals("https://example.com", resolveAddressInput("example.com"))
        assertEquals("https://www.example.com/path", resolveAddressInput("www.example.com/path"))
        assertEquals("https://example.com/path?q=1&r=2", resolveAddressInput("example.com/path?q=1&r=2"))
        assertEquals("https://sub.example.co.uk", resolveAddressInput("sub.example.co.uk"))
        assertEquals("https://example.com:8080/x", resolveAddressInput("example.com:8080/x"))
        assertEquals("https://localhost", resolveAddressInput("localhost"))
        assertEquals("https://192.168.1.1", resolveAddressInput("192.168.1.1"))
        assertEquals("https://example.com", resolveAddressInput("  example.com  "))
    }

    @Test
    fun wordsAndPhrasesBecomeSearches() {
        assertEquals(search + "hello", resolveAddressInput("hello"))
        assertEquals(search + "hello+world", resolveAddressInput("hello world"))
        assertEquals(search + "what+is+2%2B2%3F", resolveAddressInput("what is 2+2?"))
        assertEquals(search + "exam+ple.com", resolveAddressInput("exam ple.com"))
    }

    @Test
    fun linkWithSpacesBecomesSearch() {
        assertEquals(
            search + "https%3A%2F%2Fexample.com%2Fa+b",
            resolveAddressInput("https://example.com/a b"),
        )
    }

    @Test
    fun unicodeAndArabicText() {
        // Arabic phrase: a search, percent-encoded as UTF-8.
        assertEquals(
            search + "%D8%A3%D8%AE%D8%A8%D8%A7%D8%B1+%D8%A7%D9%84%D9%8A%D9%88%D9%85",
            resolveAddressInput("أخبار اليوم"),
        )
        // A single Arabic word has no dot, so it is a search too.
        assertEquals(
            search + "%D8%A7%D9%84%D8%A3%D8%AE%D8%A8%D8%A7%D8%B1",
            resolveAddressInput("الأخبار"),
        )
        // But a host-shaped name in Arabic letters is a domain, like UrlInput treats it.
        assertEquals("https://مثال.com", resolveAddressInput("مثال.com"))
    }

    @Test
    fun blankInputBecomesAnEmptySearch() {
        assertEquals(search, resolveAddressInput(""))
        assertEquals(search, resolveAddressInput("   "))
        assertEquals(search, resolveAddressInput("\n\t "))
    }
}
