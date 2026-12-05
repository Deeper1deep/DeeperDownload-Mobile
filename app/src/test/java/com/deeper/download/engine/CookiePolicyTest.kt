package com.deeper.download.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CookiePolicyTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer().also { it.start() }
    }

    @After fun stop() {
        server.shutdown()
    }

    private fun client(source: (String) -> String?) =
        OkHttpClient.Builder().addNetworkInterceptor(cookieInterceptor(source)).build()

    @Test fun addsCookiesFromTheSource() {
        server.enqueue(MockResponse())
        client { "a=1" }.newCall(Request.Builder().url(server.url("/x")).build()).execute().close()
        assertEquals("a=1", server.takeRequest().getHeader("Cookie"))
    }

    @Test fun markedRequestGetsNoCookiesAndNoMarkerReachesTheServer() {
        server.enqueue(MockResponse())
        var asked = false
        client { asked = true; "normal=1" }.newCall(
            Request.Builder().url(server.url("/x")).header(Http.NO_COOKIES_HEADER, "1").build(),
        ).execute().close()
        val seen = server.takeRequest()
        assertNull(seen.getHeader("Cookie"))
        assertNull(seen.getHeader(Http.NO_COOKIES_HEADER))
        assertEquals(false, asked)
    }

    @Test fun cookieSourceIsAskedAgainForEveryRedirectHop() {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/second").toString()))
        server.enqueue(MockResponse())
        val asked = mutableListOf<String>()
        client { url -> asked += url; "k=${asked.size}" }.newCall(Request.Builder().url(server.url("/first")).build()).execute().close()
        assertEquals("k=1", server.takeRequest().getHeader("Cookie"))
        assertEquals("k=2", server.takeRequest().getHeader("Cookie"))
        assertEquals(2, asked.size)
    }

    @Test fun existingCookieHeaderIsKept() {
        server.enqueue(MockResponse())
        client { "other=1" }.newCall(Request.Builder().url(server.url("/x")).header("Cookie", "mine=1").build()).execute().close()
        assertEquals("mine=1", server.takeRequest().getHeader("Cookie"))
    }
}
