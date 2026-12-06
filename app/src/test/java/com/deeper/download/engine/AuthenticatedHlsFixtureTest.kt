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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * The authenticated-HLS fixture (P4): one TLS site exercising D01
 * (signed-query inheritance), D02 (redirect effective URL) and D04
 * (scoped `Set-Cookie` capture) end to end, over real HTTPS.
 *
 * The site: the master playlist lives on an origin server that requires
 * the browser cookie, redirects (302) to a CDN server, whose master
 * response sets a session cookie; the variant requires the master as
 * its Referer and the segments require the captured cookie. Every
 * token and cookie value here is synthetic (`synth-*`); no real URL,
 * credential, or session is involved, and nothing is logged.
 *
 * TLS uses a self-signed `localhost` certificate embedded below as a
 * PKCS#12 keystore (test-only password `test-password`, generated with
 * `keytool -genkeypair ... -ext "SAN=dns:localhost,ip:127.0.0.1"`,
 * valid ten years from December 2026; regenerate with the same command
 * if it ever expires). The client trusts only that certificate — no
 * permissive hostname verifier, no trust-all manager — and the servers
 * are plain MockWebServer instances. Segments are unencrypted: the
 * key leg is covered by [HlsContextTest], and no WebView is involved,
 * so this proves the HTTP-context mechanism over TLS, not a real
 * site's behaviour on a phone (see the audit's device checklist).
 */
class AuthenticatedHlsFixtureTest {
    @get:Rule val tmp = TemporaryFolder()

    private val token = "synth-token-1"
    private val seg0 = byteArrayOf(0x47) + ByteArray(99) { 1 }
    private val seg1 = byteArrayOf(0x47) + ByteArray(99) { 2 }
    private val directBytes = "DIRECT".toByteArray()

    private val originSeen = CopyOnWriteArrayList<RecordedRequest>()
    private val cdnSeen = CopyOnWriteArrayList<RecordedRequest>()

    private lateinit var origin: MockWebServer
    private lateinit var cdn: MockWebServer

    @Before
    fun setUp() {
        val tls = testTls()
        cdn =
            MockWebServer().apply {
                dispatcher = cdnDispatcher()
                useHttps(tls.sslSocketFactory, false)
                start()
            }
        origin =
            MockWebServer().apply {
                dispatcher = originDispatcher()
                useHttps(tls.sslSocketFactory, false)
                start()
            }
    }

    @After
    fun tearDown() {
        if (::origin.isInitialized) origin.shutdown()
        if (::cdn.isInitialized) cdn.shutdown()
    }

    private fun originDispatcher() =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                originSeen += request
                if (!request.path.orEmpty().startsWith("/master.m3u8")) {
                    return MockResponse().setResponseCode(404)
                }
                // The master requires the browser session: without the
                // browser cookie the site refuses the playlist outright.
                if (request.getHeader("Cookie")?.contains("web=1") != true) {
                    return MockResponse().setResponseCode(403)
                }
                return MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", cdnMasterUrl())
            }
        }

    private fun cdnDispatcher() =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                cdnSeen += request
                return when (request.path.orEmpty().substringBefore('?')) {
                    "/cdn/master.m3u8" -> {
                        MockResponse()
                            .setBody(
                                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\nv.m3u8\n",
                            ).addHeader("Set-Cookie", "sess=synth-session; Path=/cdn/; Secure")
                            .addHeader("Set-Cookie", "shared=scoped; Path=/cdn/; Secure")
                    }

                    "/cdn/v.m3u8" -> {
                        MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\ns0.ts\n" +
                                "#EXTINF:6.0,\ns1.ts\n#EXT-X-ENDLIST\n",
                        )
                    }

                    "/cdn/s0.ts" -> {
                        MockResponse().setBody(Buffer().write(seg0))
                    }

                    "/cdn/s1.ts" -> {
                        MockResponse().setBody(Buffer().write(seg1))
                    }

                    "/cdn/direct.m3u8" -> {
                        MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nd0.ts\n#EXT-X-ENDLIST\n",
                        )
                    }

                    "/cdn/d0.ts" -> {
                        MockResponse().setBody(Buffer().write(directBytes))
                    }

                    else -> {
                        MockResponse().setResponseCode(404)
                    }
                }
            }
        }

    private fun cdnMasterUrl(): String = "${cdn.url("/cdn/master.m3u8")}?token=$token"

    private fun cdnVariantUrl(): String = "${cdn.url("/cdn/v.m3u8")}?token=$token"

    private fun tlsClient(): okhttp3.OkHttpClient {
        val tls = testTls()
        val provider = VolatileRequestContextProvider()
        return Http
            .newClient(provider, CookieSource { "web=1; shared=web" })
            .newBuilder()
            .sslSocketFactory(tls.sslSocketFactory, tls.trustManager)
            .build()
    }

    private class TestTls(
        val sslSocketFactory: SSLSocketFactory,
        val trustManager: X509TrustManager,
    )

    private fun testTls(): TestTls {
        val bytes = Base64.getMimeDecoder().decode(LOCALHOST_KEYSTORE_B64)
        val store = KeyStore.getInstance("PKCS12")
        store.load(ByteArrayInputStream(bytes), KEYSTORE_PASSWORD.toCharArray())
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagers.init(store, KEYSTORE_PASSWORD.toCharArray())
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagers.init(store)
        val trustManager = trustManagers.trustManagers.filterIsInstance<X509TrustManager>().single()
        val context = SSLContext.getInstance("TLS")
        context.init(keyManagers.keyManagers, arrayOf(trustManager), null)
        return TestTls(context.socketFactory, trustManager)
    }

    @Test
    fun signedRedirectingHlsUsesBrowserAndScopedCookiesWithoutLeakingThem() =
        runBlocking {
            val pageUrl = origin.url("/watch").toString()
            val part: File = tmp.root.resolve("out.ts")
            val meta: File =
                tmp.root
                    .resolve("progress")
                    .resolve("out.meta")
                    .also { it.parentFile?.mkdirs() }
            val result =
                HlsDownloader(tlsClient()).download(
                    HlsDownloader.Params(
                        playlistUrl = "${origin.url("/master.m3u8")}?token=$token",
                        target = { FileTarget.open(part) },
                        meta = meta,
                        connections = 2,
                        context = RequestContext(pageUrl = pageUrl, userAgent = "Fixture-UA"),
                    ),
                ) { _, _, _ -> }
            assertArrayEquals(seg0 + seg1, part.readBytes())
            assertEquals((seg0.size + seg1.size).toLong(), result.totalBytes)
            assertFalse("resume data is removed on success", meta.exists())

            // The origin master required the browser cookie and carried the
            // full page URL as Referer (same origin as the page).
            val masterOnOrigin =
                originSeen.singleOrNull { it.path.orEmpty().startsWith("/master.m3u8") }
                    ?: throw AssertionError("no master request reached the origin")
            assertTrue(masterOnOrigin.getHeader("Cookie")?.contains("web=1") == true)
            assertEquals(pageUrl, masterOnOrigin.getHeader("Referer"))

            // After the redirect the CDN master carries the downgraded
            // (origin-only) Referer and the signed query, but not the
            // session cookie — that cookie is only captured from this
            // response, never sent with it.
            val masterOnCdn =
                cdnSeen.singleOrNull { it.path.orEmpty().startsWith("/cdn/master.m3u8") }
                    ?: throw AssertionError("no master request reached the CDN")
            assertTrue(masterOnCdn.path.orEmpty().contains("token=$token"))
            assertEquals("https://localhost:${origin.port}", masterOnCdn.getHeader("Referer"))
            assertTrue(masterOnCdn.getHeader("Cookie")?.contains("web=1") == true)
            assertFalse(masterOnCdn.getHeader("Cookie")?.contains("sess=") == true)

            // The variant inherits the signed query (D01), resolves against
            // the effective (post-redirect) URL (D02), and carries the
            // captured cookie merged with the browser cookie (D04), the
            // download's capture winning the name collision.
            val variant =
                cdnSeen.singleOrNull { it.path.orEmpty().startsWith("/cdn/v.m3u8") }
                    ?: throw AssertionError("no variant request reached the CDN")
            assertTrue(variant.path.orEmpty().contains("token=$token"))
            assertEquals(cdnMasterUrl(), variant.getHeader("Referer"))
            val variantCookie = variant.getHeader("Cookie").orEmpty()
            assertTrue(variantCookie.contains("sess=synth-session"))
            assertTrue(variantCookie.contains("shared=scoped"))
            assertFalse("the scoped capture wins the collision", variantCookie.contains("shared=web"))
            assertTrue(variantCookie.contains("web=1"))

            // Segments inherit the query, carry the media playlist as
            // Referer, and carry the same merged cookie.
            for (name in listOf("s0.ts", "s1.ts")) {
                val segment =
                    cdnSeen.singleOrNull { it.path.orEmpty().startsWith("/cdn/$name") }
                        ?: throw AssertionError("no request for $name")
                assertTrue(segment.path.orEmpty().contains("token=$token"))
                assertEquals(cdnVariantUrl(), segment.getHeader("Referer"))
                val cookie = segment.getHeader("Cookie").orEmpty()
                assertTrue(cookie.contains("sess=synth-session"))
                assertTrue(cookie.contains("shared=scoped"))
                assertFalse(cookie.contains("shared=web"))
            }

            // A second download with a fresh context must not inherit the
            // first download's captured cookie, while the browser cookie
            // still applies: scoped cookies stay per download (D04).
            val directPart: File = tmp.root.resolve("direct.ts")
            val directMeta: File =
                tmp.root
                    .resolve("progress2")
                    .resolve("direct.meta")
                    .also { it.parentFile?.mkdirs() }
            HlsDownloader(tlsClient()).download(
                HlsDownloader.Params(
                    playlistUrl = "${cdn.url("/cdn/direct.m3u8")}?token=$token",
                    target = { FileTarget.open(directPart) },
                    meta = directMeta,
                    connections = 1,
                    context = RequestContext(pageUrl = pageUrl, userAgent = "Fixture-UA"),
                ),
            ) { _, _, _ -> }
            assertArrayEquals(directBytes, directPart.readBytes())
            val directSegment =
                cdnSeen.singleOrNull { it.path.orEmpty().startsWith("/cdn/d0.ts") }
                    ?: throw AssertionError("no direct segment request")
            val directCookie = directSegment.getHeader("Cookie").orEmpty()
            assertTrue("the browser cookie still applies", directCookie.contains("web=1"))
            assertFalse("another download's captured cookie must not leak", directCookie.contains("sess="))
            assertFalse(directCookie.contains("shared=scoped"))
        }

    companion object {
        private const val KEYSTORE_PASSWORD = "test-password"

        /**
         * The self-signed `localhost` PKCS#12 keystore for this fixture
         * only (Base64, MIME decoding tolerates the line breaks). It
         * holds one RSA key pair and its self-signed certificate
         * (`CN=localhost`, SAN `dns:localhost,ip:127.0.0.1`); it is not
         * a real credential and must never leave test code.
         */
        private val LOCALHOST_KEYSTORE_B64: String =
            """
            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
            """.trimIndent()
    }
}
