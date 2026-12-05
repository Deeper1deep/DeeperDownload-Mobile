package com.deeper.download.ui

import com.deeper.download.core.RequestContext
import com.deeper.download.engine.RequestContextInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class BrowserViewModelTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                // No provider snapshot or cookie source: the tag alone drives
                // Referer/UA, as in the pure per-hop tests (the interceptor
                // takes a provider and a cookie source, not a cookie store).
                .addInterceptor(RequestContextInterceptor(null, null))
                .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun pageContext(): RequestContext =
        RequestContext(
            pageUrl = "https://video.example.com/watch/123",
            userAgent = "SheetAgent/1",
        )

    @Test
    fun masterFetchUsesThePageContextAndVariantFetchUsesTheMasterUrl() {
        val masterBody =
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
            high.m3u8
            """.trimIndent()
        server.enqueue(MockResponse().setBody(masterBody))
        server.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nseg.ts\n"))
        runBlocking {
            val master = fetchPlaylistText(client, pageContext(), server.url("/master.m3u8").toString(), chainUrl = null)
            val variant =
                fetchPlaylistText(
                    client,
                    pageContext(),
                    server.url("/low.m3u8").toString(),
                    chainUrl = master.effectiveUrl,
                )
            assertTrue(variant.text.contains("seg.ts"))
        }
        val masterRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
        // The master fetch carries the page as its Referer chain; the playlist server is a
        // different origin from the page, so only the page origin is sent.
        assertEquals("https://video.example.com", masterRequest.getHeader("Referer"))
        val variantRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
        // The variant fetch carries the master playlist URL as its Referer chain.
        assertEquals(server.url("/master.m3u8").toString(), variantRequest.getHeader("Referer"))
    }

    @Test
    fun redirectEffectiveUrlIsTheParseBase() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/real/master.m3u8"),
        )
        server.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nseg.ts\n"))
        val fetched =
            runBlocking {
                fetchPlaylistText(client, pageContext(), server.url("/hop.m3u8").toString(), chainUrl = null)
            }
        assertEquals(server.url("/real/master.m3u8").toString(), fetched.effectiveUrl)
    }

    @Test
    fun oversizedPlaylistIsAnExplicitFailure() {
        server.enqueue(MockResponse().setBody("x".repeat(64)))
        assertThrows(PlaylistTooLargeException::class.java) {
            runBlocking {
                fetchPlaylistText(client, pageContext(), server.url("/big.m3u8").toString(), chainUrl = null, maxBytes = 32)
            }
        }
    }

    @Test
    fun cancellingTheCallerCancelsTheFetch() {
        // A body that trickles in slowly: the fetch must stop when the caller is cancelled,
        // not keep reading (or writing) after the sheet was dismissed.
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(4096) { 'x'.code.toByte() }))
                .throttleBody(64, 500, TimeUnit.MILLISECONDS)
                .setSocketPolicy(SocketPolicy.KEEP_OPEN),
        )
        runBlocking {
            val deferred =
                async {
                    fetchPlaylistText(client, pageContext(), server.url("/slow.m3u8").toString(), chainUrl = null)
                }
            delay(300)
            deferred.cancel()
            try {
                withTimeout(10_000) { deferred.await() }
                fail("the cancelled fetch should not return a playlist")
            } catch (expected: CancellationException) {
                // Expected: cancellation propagated from the caller through the fetch.
            }
            assertTrue(deferred.isCancelled)
        }
    }

    @Test
    fun pageFinishedNeedsRefreshIgnoresFragmentOnlyChanges() {
        assertTrue(pageFinishedNeedsRefresh("https://a.example.com/p", "https://a.example.com/q"))
        assertFalse(pageFinishedNeedsRefresh("https://a.example.com/p#frag", "https://a.example.com/p"))
        assertFalse(pageFinishedNeedsRefresh("https://a.example.com/p", "https://a.example.com/p"))
        assertTrue(pageFinishedNeedsRefresh("https://a.example.com/p", null))
    }

    @Test
    fun sameDocumentUrlIgnoresFragments() {
        assertTrue(sameDocumentUrl("https://a.example.com/p#x", "https://a.example.com/p#y"))
        assertFalse(sameDocumentUrl("https://a.example.com/p", "https://a.example.com/q"))
        assertFalse(sameDocumentUrl(null, "https://a.example.com/p"))
    }

    @Test
    fun fileNameDraftKeySeparatesMediaAndVariant() {
        assertEquals(
            "https://a.example.com/v.mp4|",
            fileNameDraftKey("https://a.example.com/v.mp4", null),
        )
        assertEquals(
            "https://a.example.com/v.mp4|https://cdn.example.com/720.m3u8",
            fileNameDraftKey("https://a.example.com/v.mp4", "https://cdn.example.com/720.m3u8"),
        )
        assertFalse(
            fileNameDraftKey("https://a.example.com/v.mp4", "https://cdn.example.com/720.m3u8") ==
                fileNameDraftKey("https://a.example.com/v.mp4", "https://cdn.example.com/480.m3u8"),
        )
    }
}
