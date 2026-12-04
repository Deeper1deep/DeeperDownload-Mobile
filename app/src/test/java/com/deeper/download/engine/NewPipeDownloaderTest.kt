package com.deeper.download.engine

import com.deeper.download.core.CookieSource
import com.deeper.download.core.ExtractorContext
import com.deeper.download.core.RequestContext
import com.deeper.download.core.VolatileRequestContextProvider
import okhttp3.Dns
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.localization.Localization
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The extractor bridge against a local server. Real YouTube hostnames are
 * used in the request URLs with DNS overridden to loopback, so the
 * downloader's YouTube-host checks run exactly as in production while no
 * real network is touched. The server is plain `http`, so no Cookie is
 * ever expected (HTTPS-only rule, proven in [RequestContextInterceptorTest]).
 */
class NewPipeDownloaderTest {

    private val seen = CopyOnWriteArrayList<RecordedRequest>()
    private lateinit var web: MockWebServer
    private lateinit var downloader: NewPipeDownloader

    private val loopbackDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            listOf(InetAddress.getByName("127.0.0.1"))
    }

    @Before
    fun setUp() {
        web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen += request
                    return MockResponse().setBody("ok")
                }
            }
            start()
        }
        val provider = VolatileRequestContextProvider()
        val client = Http.newClient(provider, CookieSource { "session=1" })
            .newBuilder().dns(loopbackDns).build()
        downloader = NewPipeDownloader(client)
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    private fun extractorRequest(url: String, headers: Map<String, List<String>> = emptyMap()): Request =
        Request.newBuilder().get(url).headers(headers).localization(Localization.DEFAULT).build()

    private fun youtubeUrl(path: String): String = "http://www.youtube.com:${web.port}$path"

    @Test
    fun scopedContextAppliesTheWatchOriginAsRefererAndNoOrigin() {
        val scoped = RequestContext(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Context-UA",
            sendOrigin = false,
        )
        ExtractorContext.runWith(scoped) {
            downloader.execute(extractorRequest(youtubeUrl("/watch?v=dQw4w9WgXcQ")))
        }
        val recorded = seen.single()
        // Cross-origin hop (different scheme/port than the watch URL), so
        // the Referer is downgraded to the watch origin; never an Origin.
        assertEquals("https://www.youtube.com", recorded.getHeader("Referer"))
        assertNull(recorded.getHeader("Origin"))
        assertEquals("Context-UA", recorded.getHeader("User-Agent"))
        assertNull(recorded.getHeader("Cookie"))
        assertNull("the scoped context must be cleared after extraction", ExtractorContext.current)
    }

    @Test
    fun extractorSetRefererAndUserAgentAreNeverOverridden() {
        val scoped = RequestContext(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Context-UA",
            sendOrigin = false,
        )
        val headers = mapOf(
            "Referer" to listOf("https://extractor.example/referer"),
            "User-Agent" to listOf("Extractor-UA"),
        )
        ExtractorContext.runWith(scoped) {
            downloader.execute(extractorRequest(youtubeUrl("/youtubei/v1/player"), headers))
        }
        val recorded = seen.single()
        assertEquals("https://extractor.example/referer", recorded.getHeader("Referer"))
        assertEquals("Extractor-UA", recorded.getHeader("User-Agent"))
        assertNull(recorded.getHeader("Origin"))
    }

    @Test
    fun extractorSetRefererIsPreservedButScopedUaAppliesWhenExtractorSetNone() {
        val scoped = RequestContext(
            pageUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            userAgent = "Context-UA",
            sendOrigin = false,
        )
        val headers = mapOf("Referer" to listOf("https://extractor.example/referer"))
        ExtractorContext.runWith(scoped) {
            downloader.execute(extractorRequest(youtubeUrl("/youtubei/v1/player"), headers))
        }
        val recorded = seen.single()
        assertEquals("https://extractor.example/referer", recorded.getHeader("Referer"))
        assertEquals("Context-UA", recorded.getHeader("User-Agent"))
        assertNull(recorded.getHeader("Origin"))
    }

    @Test
    fun lookalikeGooglevideoHostGetsNoFallbackReferer() {
        val url = "http://fakegooglevideo.com:${web.port}/videoplayback?expire=1"
        downloader.execute(extractorRequest(url))
        val recorded = seen.single()
        assertNull("a lookalike host must not get the YouTube fallback", recorded.getHeader("Referer"))
        assertEquals(Http.USER_AGENT, recorded.getHeader("User-Agent"))
    }

    @Test
    fun withoutAScopedContextTheRootRefererAndFixedUserAgentApply() {
        downloader.execute(extractorRequest(youtubeUrl("/watch?v=dQw4w9WgXcQ")))
        val recorded = seen.single()
        assertEquals("https://www.youtube.com/", recorded.getHeader("Referer"))
        assertEquals(Http.USER_AGENT, recorded.getHeader("User-Agent"))
        assertNull(recorded.getHeader("Origin"))
    }

    @Test
    fun googlevideoFallbackUsesTheRootRefererToo() {
        val url = "http://rr1.googlevideo.com:${web.port}/videoplayback?expire=1"
        downloader.execute(extractorRequest(url))
        val recorded = seen.single()
        assertEquals("https://www.youtube.com/", recorded.getHeader("Referer"))
        assertEquals(Http.USER_AGENT, recorded.getHeader("User-Agent"))
    }

    @Test
    fun postBodyIsSent() {
        val body = "payload".toByteArray()
        val request = Request.newBuilder().post(youtubeUrl("/youtubei/v1/player"), body)
            .headers(emptyMap()).localization(Localization.DEFAULT).build()
        downloader.execute(request)
        val recorded = seen.single()
        assertEquals("POST", recorded.method)
        assertArrayEquals(body, recorded.body.readByteArray())
    }

    @Test
    fun extractorContextIsClearedEvenWhenExecutionFails() {
        val scoped = RequestContext("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Context-UA", sendOrigin = false)
        // A client that fails before any network: the holder must still clear.
        val failing = NewPipeDownloader(
            Http.newClient().newBuilder().dns(loopbackDns)
                .addInterceptor { throw java.io.IOException("down") }.build(),
        )
        val error = runCatching {
            ExtractorContext.runWith(scoped) {
                failing.execute(extractorRequest(youtubeUrl("/watch?v=dQw4w9WgXcQ")))
            }
        }.exceptionOrNull()
        assertTrue(error is java.io.IOException)
        assertNull(ExtractorContext.current)
    }
}
