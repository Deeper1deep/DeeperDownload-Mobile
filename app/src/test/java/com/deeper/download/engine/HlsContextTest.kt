package com.deeper.download.engine

import com.deeper.download.core.CookieSource
import com.deeper.download.core.RequestContext
import com.deeper.download.core.VolatileRequestContextProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HLS sub-requests re-derive their context from the playlist URL they were
 * resolved from. The server here is plain `http`, so the HTTPS-only cookie
 * rule correctly sends no Cookie at all (cookie attachment over `https` is
 * proven in [RequestContextInterceptorTest]); what this test proves is the
 * per-sub-request Referer chain, the variant choice, and the 403 behaviour.
 */
class HlsContextTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pieces = listOf(ByteArray(100) { 1 }, ByteArray(100) { 2 })
    private val key = ByteArray(16) { 7 }
    private val seen = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile private var encrypted = false
    @Volatile private var masterStatus = 200
    @Volatile private var masterFailuresLeft = 0

    private lateinit var web: MockWebServer

    private val part: File get() = tmp.root.resolve("out.ts")
    private val metaFile: File get() = tmp.root.resolve("progress").resolve("out.meta").also { it.parentFile.mkdirs() }

    @Before
    fun setUp() {
        web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen += request
                    val path = request.path.orEmpty()
                    return when {
                        path == "/master.m3u8" -> {
                            if (masterFailuresLeft > 0) {
                                masterFailuresLeft--
                                MockResponse().setResponseCode(503)
                            } else if (masterStatus != 200) MockResponse().setResponseCode(masterStatus)
                            else MockResponse().setBody(
                                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\nlow.m3u8\n" +
                                    "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720\nhigh.m3u8\n",
                            )
                        }
                        path == "/low.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nlow0.ts\n#EXT-X-ENDLIST\n",
                        )
                        path == "/high.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n" +
                                (if (encrypted) "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n" else "") +
                                "#EXTINF:6.0,\nseg0.ts\n#EXTINF:6.0,\nseg1.ts\n#EXT-X-ENDLIST\n",
                        )
                        path == "/key.bin" -> MockResponse().setBody(Buffer().write(key))
                        path == "/seg0.ts" -> MockResponse().setBody(Buffer().write(segmentBytes(0)))
                        path == "/seg1.ts" -> MockResponse().setBody(Buffer().write(segmentBytes(1)))
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    private fun segmentBytes(index: Int): ByteArray {
        if (!encrypted) return pieces[index]
        val iv = ByteArray(16).also { it[15] = index.toByte() }
        return Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(pieces[index])
        }
    }

    private fun downloader(): HlsDownloader {
        val provider = VolatileRequestContextProvider()
        return HlsDownloader(Http.newClient(provider, CookieSource { "session=xyz" }))
    }

    private fun params(): HlsDownloader.Params {
        val pageUrl = web.url("/watch").toString()
        return HlsDownloader.Params(
            playlistUrl = web.url("/master.m3u8").toString(),
            target = { FileTarget.open(part) },
            meta = metaFile,
            connections = 2,
            context = RequestContext(pageUrl = pageUrl, userAgent = "Tag-UA"),
        )
    }

    private fun header(path: String, name: String): String? =
        seen.firstOrNull { it.path == path }?.getHeader(name)

    @Test
    fun eachSubrequestCarriesTheRefererOfThePlaylistItCameFrom() = runBlocking {
        downloader().download(params()) { _, _, _ -> }
        assertArrayEquals(pieces[0] + pieces[1], part.readBytes())

        val masterUrl = web.url("/master.m3u8").toString()
        val variantUrl = web.url("/high.m3u8").toString()
        val pageUrl = web.url("/watch").toString()

        // The master is fetched for the page: full page URL as Referer.
        assertEquals(pageUrl, header("/master.m3u8", "Referer"))
        // The variant is resolved from the master: master URL as Referer.
        assertEquals(masterUrl, header("/high.m3u8", "Referer"))
        // Segments are resolved from the media playlist: media URL as Referer.
        assertEquals(variantUrl, header("/seg0.ts", "Referer"))
        assertEquals(variantUrl, header("/seg1.ts", "Referer"))
        // The lower variant is never fetched.
        assertTrue("low variant must not be requested", seen.none { it.path == "/low.m3u8" })

        // Same-origin hops: no Origin, and the tag UA everywhere.
        for (path in listOf("/master.m3u8", "/high.m3u8", "/seg0.ts", "/seg1.ts")) {
            assertNull("$path must carry no Origin (same origin)", header(path, "Origin"))
            assertEquals("Tag-UA", header(path, "User-Agent"))
            assertNull("$path must carry no Cookie over http", header(path, "Cookie"))
        }
    }

    @Test
    fun encryptedPlaylistFetchesTheKeyWithTheMediaPlaylistAsReferer() = runBlocking {
        encrypted = true
        downloader().download(params()) { _, _, _ -> }
        assertArrayEquals(pieces[0] + pieces[1], part.readBytes())
        assertEquals(web.url("/high.m3u8").toString(), header("/key.bin", "Referer"))
        assertEquals("Tag-UA", header("/key.bin", "User-Agent"))
    }

    @Test
    fun master403SurfacesOnceWithoutRetry() {
        masterStatus = 403
        val error = runCatching { runBlocking { downloader().download(params()) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is SegmentedDownloader.HttpStatusException)
        assertEquals(403, (error as SegmentedDownloader.HttpStatusException).code)
        assertEquals("a 403 must not be retried", 1, seen.count { it.path == "/master.m3u8" })
    }

    @Test
    fun master503IsRetriedWithBackoffUntilItSucceeds() = runBlocking {
        masterFailuresLeft = 2
        downloader().download(params()) { _, _, _ -> }
        assertArrayEquals(pieces[0] + pieces[1], part.readBytes())
        assertEquals("two 503s then one success", 3, seen.count { it.path == "/master.m3u8" })
    }

    @Test
    fun redirectMasterResolvesRelativesAgainstTheEffectiveUrl() = runBlocking {
        val secondSeen = CopyOnWriteArrayList<RecordedRequest>()
        val second = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    secondSeen += request
                    return when (request.path) {
                        "/cdn/master.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\nv.m3u8\n",
                        )
                        "/cdn/v.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\ns0.ts\n#EXT-X-ENDLIST\n",
                        )
                        "/cdn/s0.ts" -> MockResponse().setBody(Buffer().write(pieces[0]))
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        try {
            val redirecting = MockWebServer().apply {
                dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        seen += request
                        return MockResponse().setResponseCode(302)
                            .addHeader("Location", second.url("/cdn/master.m3u8").toString())
                    }
                }
                start()
            }
            try {
                val redirectParams = HlsDownloader.Params(
                    playlistUrl = redirecting.url("/master.m3u8").toString(),
                    target = { FileTarget.open(part) },
                    meta = metaFile,
                    connections = 2,
                    context = RequestContext(pageUrl = web.url("/watch").toString(), userAgent = "Tag-UA"),
                )
                downloader().download(redirectParams) { _, _, _ -> }
                assertArrayEquals(pieces[0], part.readBytes())
                // The variant and segment were resolved against the
                // redirect target, never against the original URL.
                assertTrue("variant fetched from the redirect target", secondSeen.any { it.path == "/cdn/v.m3u8" })
                assertTrue("segment fetched from the redirect target", secondSeen.any { it.path == "/cdn/s0.ts" })
                assertTrue("no variant request hit the redirecting server", seen.none { it.path == "/v.m3u8" })
                val variantRequest = secondSeen.first { it.path == "/cdn/v.m3u8" }
                assertEquals(second.url("/cdn/master.m3u8").toString(), variantRequest.getHeader("Referer"))
            } finally {
                redirecting.shutdown()
            }
        } finally {
            second.shutdown()
        }
    }
}
