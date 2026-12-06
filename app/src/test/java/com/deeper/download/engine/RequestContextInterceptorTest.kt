package com.deeper.download.engine

import com.deeper.download.core.CookieSource
import com.deeper.download.core.RequestContext
import com.deeper.download.core.VolatileRequestContextProvider
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RequestContextInterceptorTest {

    /** Returns a different cookie per server port, so a leak across hops is visible. */
    private class PortCookies(private val first: MockWebServer, private val second: MockWebServer) : CookieSource {
        override fun cookiesFor(url: String): String? = when {
            url.contains(":${first.port}") -> "hop-a=1"
            url.contains(":${second.port}") -> "hop-b=2"
            else -> null
        }
    }

    private fun httpsRequest(url: String): Request = Request.Builder().url(url).build()

    private fun tagged(url: String, context: RequestContext): Request =
        httpsRequest(url).newBuilder().tag(RequestContext::class.java, context).build()

    @Test
    fun extraHeadersWinAndCookieStaysOnItsSite() {
        val context = RequestContext(
            "https://www.example.com/v", "Tag-UA",
            extraHeaders = mapOf("User-Agent" to "Reader-UA", "Referer" to "https://www.example.com/", "Cookie" to "s=1"),
            extraHeaderHosts = setOf("v16.example.com"),
        )
        val same = RequestContextInterceptor.applyContext(tagged("https://v16.example.com/a.mp4", context), null, null)
        assertEquals("Reader-UA", same.header("User-Agent"))
        assertEquals("https://www.example.com/", same.header("Referer"))
        assertEquals("s=1", same.header("Cookie"))
        val other = RequestContextInterceptor.applyContext(tagged("https://cdn.other.net/a.mp4", context), null, null)
        assertNotEquals("Reader-UA", other.header("User-Agent"))
        assertNull(other.header("Cookie"))
    }

    // ---- The pure per-hop decision (https URLs MockWebServer cannot serve) ----

    @Test
    fun sameOriginHopGetsTheFullRefererAndNoOrigin() {
        val context = RequestContext("https://cdn.example.com/watch/page", "Tag-UA")
        val result = RequestContextInterceptor.applyContext(
            tagged("https://cdn.example.com/seg0.ts", context),
            snapshot = null,
            cookieSource = CookieSource { "session=abc" },
        )
        assertEquals("https://cdn.example.com/watch/page", result.header("Referer"))
        assertNull("same-origin GETs carry no Origin", result.header("Origin"))
        assertEquals("Tag-UA", result.header("User-Agent"))
        assertEquals("session=abc", result.header("Cookie"))
    }

    @Test
    fun crossOriginHopDowngradesRefererToTheOriginAndSendsOrigin() {
        val context = RequestContext("https://page.example.com/watch?v=x&list=PL1", "Tag-UA")
        val result = RequestContextInterceptor.applyContext(
            tagged("https://cdn.example.com/master.m3u8", context),
            snapshot = null,
            cookieSource = CookieSource { "cdn-session=1" },
        )
        assertEquals("https://page.example.com", result.header("Referer"))
        assertEquals("https://page.example.com", result.header("Origin"))
        assertEquals("cdn-session=1", result.header("Cookie"))
    }

    @Test
    fun cookieIsRecomputedForEachHopUrl() {
        val context = RequestContext("https://page.example.com/watch", "Tag-UA")
        val cookies = CookieSource { url -> if (url.contains("a.example")) "a=1" else "b=2" }
        // Simulate two hops of one redirect chain through the decision
        // function: the second hop must carry only the second hop's cookie.
        val hop1 = RequestContextInterceptor.applyContext(
            tagged("https://a.example.com/start", context),
            snapshot = null,
            cookieSource = cookies,
        )
        val hop2 = RequestContextInterceptor.applyContext(
            tagged("https://b.example.com/final", context),
            snapshot = null,
            cookieSource = cookies,
        )
        assertEquals("a=1", hop1.header("Cookie"))
        assertEquals("b=2", hop2.header("Cookie"))
    }

    @Test
    fun httpHopNeverCarriesACookieEvenWhenTheStoreHasOne() {
        val context = RequestContext("https://page.example.com/watch", "Tag-UA")
        val result = RequestContextInterceptor.applyContext(
            Request.Builder().url("http://cdn.example.com/master.m3u8")
                .tag(RequestContext::class.java, context).build(),
            snapshot = null,
            cookieSource = CookieSource { "session=abc" },
        )
        assertNull(result.header("Cookie"))
        assertEquals("https://page.example.com", result.header("Referer"))
    }

    @Test
    fun noContextMeansOnlyTheFixedUserAgentFallback() {
        val result = RequestContextInterceptor.applyContext(
            httpsRequest("https://cdn.example.com/file.mp4"),
            snapshot = null,
            cookieSource = null,
        )
        assertEquals(Http.USER_AGENT, result.header("User-Agent"))
        assertNull(result.header("Referer"))
        assertNull(result.header("Origin"))
        assertNull(result.header("Cookie"))
    }

    @Test
    fun snapshotSuppliesTheUserAgentButNeverAReferer() {
        val snapshot = RequestContext("https://page.example.com/watch", "Snapshot-UA")
        val result = RequestContextInterceptor.applyContext(
            httpsRequest("https://filter.example.com/list.txt"),
            snapshot = snapshot,
            cookieSource = null,
        )
        assertEquals("Snapshot-UA", result.header("User-Agent"))
        assertNull("an unrelated fetch must not inherit the tab's page", result.header("Referer"))
        assertNull(result.header("Origin"))
    }

    @Test
    fun explicitCookieOnAnUntaggedHttpsRequestIsPreserved() {
        val result = RequestContextInterceptor.applyContext(
            httpsRequest("https://cdn.example.com/file.mp4").newBuilder().header("Cookie", "caller=1").build(),
            snapshot = null,
            cookieSource = CookieSource { "store=2" },
        )
        assertEquals("caller=1", result.header("Cookie"))
    }

    @Test
    fun extractorContextNeverGetsAnOriginAndExtractorHeadersWin() {
        val context = RequestContext(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Snapshot-UA",
            sendOrigin = false,
        )
        val request = tagged("https://www.youtube.com/youtubei/v1/player", context)
            .newBuilder()
            .header("User-Agent", "Extractor-UA")
            .header("X-Custom", "kept")
            .build()
        val result = RequestContextInterceptor.applyContext(request, snapshot = null, cookieSource = null)
        assertNull(result.header("Origin"))
        assertEquals("Extractor-UA", result.header("User-Agent"))
        assertEquals("kept", result.header("X-Custom"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", result.header("Referer"))
    }

    @Test
    fun tagWithNoPageUrlRemovesALeftoverReferer() {
        val context = RequestContext(pageUrl = null, userAgent = "Tag-UA")
        val request = tagged("https://cdn.example.com/seg.ts", context)
            .newBuilder().header("Referer", "https://previous.example.com/").build()
        val result = RequestContextInterceptor.applyContext(request, snapshot = null, cookieSource = null)
        assertNull(result.header("Referer"))
        assertNull(result.header("Origin"))
    }

    @Test
    fun cookieSourceFailureYieldsNoCookieInsteadOfACrash() {
        val context = RequestContext("https://page.example.com/watch", "Tag-UA")
        val result = RequestContextInterceptor.applyContext(
            tagged("https://cdn.example.com/master.m3u8", context),
            snapshot = null,
            cookieSource = CookieSource { throw RuntimeException("store unavailable") },
        )
        assertNull(result.header("Cookie"))
        assertEquals("https://page.example.com", result.header("Referer"))
    }

    @Test
    fun scopedDownloadCookiesMergeWithWebViewCookiesOnHttpsOnly() {
        val store = com.deeper.download.core.ScopedCookieStore()
        store.storeFrom(
            "https://cdn.example.com/master.m3u8",
            listOf("sess=captured; Path=/; Secure", "shared=scoped; Path=/"),
        )
        val context = RequestContext(
            "https://page.example.com/watch",
            "Tag-UA",
            scopedCookies = store,
        )
        val https = RequestContextInterceptor.applyContext(
            tagged("https://cdn.example.com/seg0.ts", context),
            snapshot = null,
            cookieSource = CookieSource { "web=1; shared=web" },
        )
        // Both sources reach the hop; the download's own capture wins a name collision.
        assertEquals("web=1; shared=scoped; sess=captured", https.header("Cookie"))
        val http = RequestContextInterceptor.applyContext(
            Request.Builder().url("http://cdn.example.com/seg0.ts")
                .tag(RequestContext::class.java, context).build(),
            snapshot = null,
            cookieSource = CookieSource { "web=1" },
        )
        assertNull("scoped cookies never travel over cleartext", http.header("Cookie"))
    }

    @Test
    fun scopedCookiesOfOneDownloadNeverReachAnotherDownloadsHop() {
        val storeA = com.deeper.download.core.ScopedCookieStore()
        storeA.storeFrom("https://cdn.example.com/master.m3u8", listOf("a=1; Path=/"))
        val storeB = com.deeper.download.core.ScopedCookieStore()
        val contextB = RequestContext("https://page.example.com/watch", "Tag-UA", scopedCookies = storeB)
        val result = RequestContextInterceptor.applyContext(
            tagged("https://cdn.example.com/seg0.ts", contextB),
            snapshot = null,
            cookieSource = CookieSource { null },
        )
        assertNull(result.header("Cookie"))
    }

    @Test
    fun mergeCookieHeadersLetsTheSecondWinNameCollisions() {
        assertEquals("a=1; b=2", RequestContextInterceptor.mergeCookieHeaders("a=1", "b=2"))
        assertEquals("a=scoped", RequestContextInterceptor.mergeCookieHeaders("a=web", "a=scoped"))
        assertEquals("a=1", RequestContextInterceptor.mergeCookieHeaders("a=1", null))
        assertEquals("a=1", RequestContextInterceptor.mergeCookieHeaders(null, "a=1"))
        assertNull(RequestContextInterceptor.mergeCookieHeaders(null, null))
    }

    @Test
    fun preserveCallerRefererKeepsTheExtractorRefererVerbatim() {
        val context = RequestContext(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Context-UA",
            sendOrigin = false,
            preserveCallerReferer = true,
        )
        val request = tagged("https://www.youtube.com/youtubei/v1/player", context)
            .newBuilder().header("Referer", "https://extractor.example/referer").build()
        val result = RequestContextInterceptor.applyContext(request, snapshot = null, cookieSource = null)
        assertEquals("https://extractor.example/referer", result.header("Referer"))
        assertNull(result.header("Origin"))
        assertEquals("Context-UA", result.header("User-Agent"))
    }

    // ---- The network interceptor really runs per redirect hop ----

    private lateinit var first: MockWebServer
    private lateinit var second: MockWebServer
    private val firstSeen = CopyOnWriteArrayList<RecordedRequest>()
    private val secondSeen = CopyOnWriteArrayList<RecordedRequest>()

    @Before
    fun setUpServers() {
        first = MockWebServer()
        second = MockWebServer()
        first.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                firstSeen += request
                return MockResponse().setResponseCode(302)
                    .addHeader("Location", second.url("/final").toString())
            }
        }
        second.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                secondSeen += request
                return MockResponse().setBody("ok")
            }
        }
        first.start()
        second.start()
    }

    @After
    fun tearDownServers() {
        first.shutdown()
        second.shutdown()
    }

    @Test
    fun redirectChainReappliesContextPerHopAndKeepsNoCookieOnHttp() {
        val provider = VolatileRequestContextProvider()
        val client = Http.newClient(provider, PortCookies(first, second))
        val context = RequestContext(
            pageUrl = "https://page.example.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Tag-UA",
        )
        val request = Request.Builder().url(first.url("/start"))
            .tag(RequestContext::class.java, context)
            .build()
        val body = client.newCall(request).execute().use { it.body?.string() }
        assertEquals("ok", body)
        assertEquals(1, firstSeen.size)
        assertEquals(1, secondSeen.size)

        // Hop 2 (a different host/port) was re-derived from the tag: the
        // Referer is downgraded to the page origin, and Origin matches it.
        // Both hops are plain http, so neither may carry a Cookie even
        // though the fake store returns one for each hop's URL.
        val hop2 = secondSeen.single()
        assertEquals("https://page.example.com", hop2.getHeader("Referer"))
        assertEquals("https://page.example.com", hop2.getHeader("Origin"))
        assertEquals("Tag-UA", hop2.getHeader("User-Agent"))
        assertNull(hop2.getHeader("Cookie"))
        assertNull(firstSeen.single().getHeader("Cookie"))

        // The tag survives the follow-up: without it, hop 2 would have no
        // Referer/Origin at all. A second, untagged request gets none.
        val untagged = client.newCall(Request.Builder().url(second.url("/final")).build())
            .execute().use { it.body?.string() }
        assertEquals("ok", untagged)
        assertEquals(2, secondSeen.size)
        assertNull(secondSeen.last().getHeader("Referer"))
    }

    @Test
    fun interceptorWithoutAClientContextStillSendsTheFallbackUserAgent() {
        val client = Http.newClient()
        val body = client.newCall(Request.Builder().url(second.url("/final")).build())
            .execute().use { it.body?.string() }
        assertEquals("ok", body)
        assertEquals(Http.USER_AGENT, secondSeen.single().getHeader("User-Agent"))
    }
}
