package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestContextTest {

    @Test
    fun refererStripsTheFragment() {
        val context = RequestContext("https://video.example.com/watch/1#t=30", "UA")
        assertEquals("https://video.example.com/watch/1", context.referer)
    }

    @Test
    fun originIsSchemeHostAndNonDefaultPort() {
        assertEquals("https://video.example.com", RequestContext("https://video.example.com/watch/1", null).origin)
        assertEquals("http://host:8080", RequestContext("http://host:8080/a", null).origin)
        assertNull(RequestContext("about:blank", null).origin)
        assertNull(RequestContext(null, null).origin)
        assertNull(RequestContext(null, null).referer)
    }

    @Test
    fun forSubrequestMovesTheChainToThePlaylistUrl() {
        val page = RequestContext("https://page.example.com/watch", "UA")
        val sub = page.forSubrequest("https://cdn.example.com/master.m3u8")
        assertEquals("https://cdn.example.com/master.m3u8", sub.referer)
        assertEquals("https://cdn.example.com", sub.origin)
        assertEquals("UA", sub.userAgent)
        // The page context itself is unchanged (immutable).
        assertEquals("https://page.example.com/watch", page.referer)
        assertFalse(sub.incognito)
    }

    @Test
    fun toHeadersMatchesTheOldFrozenHeaderMap() {
        val headers = RequestContext("https://video.example.com/watch/1#t", "Mozilla/5.0 Test").toHeaders()
        assertEquals(
            mapOf(
                "Referer" to "https://video.example.com/watch/1",
                "Origin" to "https://video.example.com",
                "User-Agent" to "Mozilla/5.0 Test",
            ),
            headers,
        )
        assertEquals(emptyMap<String, String>(), RequestContext(null, null).toHeaders())
    }

    @Test
    fun fromHeadersRoundTripsToHeaders() {
        val original = RequestContext("https://video.example.com/watch/1", "UA")
        val rebuilt = RequestContext.fromHeaders(original.toHeaders())
        assertEquals(original.pageUrl, rebuilt.pageUrl)
        assertEquals(original.userAgent, rebuilt.userAgent)
    }

    @Test
    fun providerSnapshotIsReadableAndReplaceable() {
        val provider = VolatileRequestContextProvider()
        assertNull(provider.current)
        val context = RequestContext("https://page.example.com/", "UA", incognito = true)
        provider.current = context
        assertEquals(context, provider.current)
    }

    @Test
    fun extractorContextIsScopedToTheBlockAndClearedAfter() {
        assertNull(ExtractorContext.current)
        val context = RequestContext("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "UA", sendOrigin = false)
        val seen = ExtractorContext.runWith(context) { ExtractorContext.current }
        assertEquals(context, seen)
        assertNull("the scoped context must not leak past the block", ExtractorContext.current)

        val failure = runCatching {
            ExtractorContext.runWith(context) { throw IllegalStateException("boom") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertNull("the scoped context must be cleared even on failure", ExtractorContext.current)
    }

    @Test
    fun extractorContextRestoresAnOuterContextAfterNesting() {
        val outer = RequestContext("https://www.youtube.com/watch?v=AAAAAAAAAAA", "UA")
        val inner = RequestContext("https://www.youtube.com/watch?v=BBBBBBBBBBB", "UA")
        ExtractorContext.runWith(outer) {
            ExtractorContext.runWith(inner) { assertEquals(inner, ExtractorContext.current) }
            assertEquals(outer, ExtractorContext.current)
        }
        assertNull(ExtractorContext.current)
    }
}
