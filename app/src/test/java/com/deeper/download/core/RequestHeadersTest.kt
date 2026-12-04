package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class RequestHeadersTest {
    @Test
    fun previewHeadersSameOriginCarryTheFullRefererAndNoOrigin() {
        val headers =
            RequestHeaders.previewHeaders(
                pageUrl = "https://video.example.com/watch/123",
                userAgent = "TestAgent/1",
                targetUrl = "https://video.example.com/clip.mp4",
            )
        assertEquals("TestAgent/1", headers["User-Agent"])
        assertEquals("https://video.example.com/watch/123", headers["Referer"])
        assertFalse("no Origin for a same-origin hop", headers.containsKey("Origin"))
        assertFalse("preview headers never carry a Cookie", headers.containsKey("Cookie"))
    }

    @Test
    fun previewHeadersCrossOriginDowngradeTheRefererAndAddOrigin() {
        val headers =
            RequestHeaders.previewHeaders(
                pageUrl = "https://video.example.com/watch/123",
                userAgent = "TestAgent/1",
                targetUrl = "https://cdn.example.com/clip.mp4",
            )
        assertEquals("https://video.example.com", headers["Referer"])
        assertEquals("https://video.example.com", headers["Origin"])
    }

    @Test
    fun previewHeadersWithoutOriginWhenSendOriginIsFalse() {
        val headers =
            RequestHeaders.previewHeaders(
                pageUrl = "https://video.example.com/watch/123",
                userAgent = "TestAgent/1",
                targetUrl = "https://cdn.example.com/clip.mp4",
                sendOrigin = false,
            )
        assertEquals("https://video.example.com", headers["Referer"])
        assertFalse(headers.containsKey("Origin"))
    }

    @Test
    fun previewHeadersKeepAnExplicitPortInTheOrigin() {
        val headers =
            RequestHeaders.previewHeaders(
                pageUrl = "https://video.example.com:8443/watch",
                userAgent = "TestAgent/1",
                targetUrl = "https://cdn.example.com/clip.mp4",
            )
        assertEquals("https://video.example.com:8443", headers["Referer"])
        assertEquals("https://video.example.com:8443", headers["Origin"])
    }

    @Test
    fun previewHeadersWithoutAPageUrlHaveNoRefererOrOrigin() {
        val headers =
            RequestHeaders.previewHeaders(
                pageUrl = null,
                userAgent = "TestAgent/1",
                targetUrl = "https://cdn.example.com/clip.mp4",
            )
        assertFalse(headers.containsKey("Referer"))
        assertFalse(headers.containsKey("Origin"))
        assertEquals("TestAgent/1", headers["User-Agent"])
    }

    @Test
    fun requestContextPreviewHeadersDelegateToTheSamePolicy() {
        val context =
            RequestContext(
                pageUrl = "https://video.example.com/watch/123",
                userAgent = "TestAgent/1",
            )
        val headers = context.previewHeaders("https://cdn.example.com/clip.mp4")
        assertEquals("https://video.example.com", headers["Referer"])
        assertEquals("https://video.example.com", headers["Origin"])
        assertFalse(headers.containsKey("Cookie"))
        // The blanket toHeaders() behaviour is unchanged (D22): it still carries the full
        // chain Referer; the per-hop interceptor strips or sets Origin as each hop requires.
        val blanket = context.toHeaders()
        assertEquals("https://video.example.com/watch/123", blanket["Referer"])
        assertEquals("https://video.example.com", blanket["Origin"])
    }

    @Test
    fun readAtMostReturnsTheBytesWithinTheCap() {
        val input = ByteArrayInputStream("hello".toByteArray())
        assertEquals("hello", RequestHeaders.readAtMost(input, 5)?.decodeToString())
    }

    @Test
    fun readAtMostReturnsNullPastTheCapWithoutReadingEverything() {
        val big = ByteArray(1024) { 'x'.code.toByte() }
        assertNull(RequestHeaders.readAtMost(ByteArrayInputStream(big), 10))
    }

    @Test
    fun readAtMostAcceptsAnEmptyBody() {
        assertEquals(0, RequestHeaders.readAtMost(ByteArrayInputStream(ByteArray(0)), 10)?.size)
    }
}
