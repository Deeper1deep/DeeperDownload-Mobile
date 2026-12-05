package com.deeper.download.engine

import com.deeper.download.core.RequestSecurity
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The credential guard on the app's HTTP client, against a local plain-HTTP server. */
class HttpGuardTest {

    private lateinit var web: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        web = MockWebServer().also { it.start() }
        client = Http.newClient()
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    @Test
    fun noCookieIsSentOverPlainHttp() {
        web.enqueue(MockResponse().setBody("ok"))
        client.newCall(Request.Builder().url(web.url("/file")).build()).execute().use { assertEquals(200, it.code) }
        assertNull(web.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun cookieAndAuthorizationSetByTheCallerAreRemovedOverPlainHttp() {
        web.enqueue(MockResponse().setBody("ok"))
        val request = Request.Builder().url(web.url("/file"))
            .header("Cookie", "a=b")
            .header("Authorization", "Bearer secret")
            .header("Proxy-Authorization", "Basic secret")
            .build()
        client.newCall(request).execute().close()
        val seen = web.takeRequest()
        assertNull(seen.getHeader("Cookie"))
        assertNull(seen.getHeader("Authorization"))
        assertNull(seen.getHeader("Proxy-Authorization"))
    }

    @Test
    fun otherHeadersAreLeftAlone() {
        web.enqueue(MockResponse().setBody("ok"))
        client.newCall(Request.Builder().url(web.url("/x")).header("Referer", "https://site.example/page").build()).execute().close()
        assertEquals("https://site.example/page", web.takeRequest().getHeader("Referer"))
    }

    @Test
    fun aRedirectToANonWebSchemeIsBlocked() {
        web.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "ftp://example.com/f"))
        val error = runCatching { client.newCall(Request.Builder().url(web.url("/x")).build()).execute().close() }.exceptionOrNull()
        assertTrue(error is BlockedRedirectException)
        assertEquals(RequestSecurity.RedirectVerdict.UNSUPPORTED_SCHEME, (error as BlockedRedirectException).reason)
    }

    @Test
    fun aRedirectWithinPlainHttpIsFollowedWithoutCredentials() {
        val other = MockWebServer().also { it.start() }
        try {
            other.enqueue(MockResponse().setBody("done"))
            web.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/final").toString()))
            val request = Request.Builder().url(web.url("/start")).header("Authorization", "Bearer secret").build()
            client.newCall(request).execute().use { assertEquals("done", it.body!!.string()) }
            assertNull(web.takeRequest().getHeader("Authorization"))
            val second = other.takeRequest()
            assertNull(second.getHeader("Authorization"))
            assertNull(second.getHeader("Cookie"))
        } finally {
            other.shutdown()
        }
    }
}
