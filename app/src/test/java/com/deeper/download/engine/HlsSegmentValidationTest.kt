package com.deeper.download.engine

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Segment validation (D06), beyond the truncated/HTML cases already
 * covered in [HlsDownloaderTest]: an empty body, an HTML init section,
 * an XHTML segment, and an HTML key body must all fail as stream
 * errors — never as completed files — with resume data kept whenever
 * a good piece was already written.
 */
class HlsSegmentValidationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val segBytes = listOf(ByteArray(50) { 0 }, ByteArray(50) { 1 }, ByteArray(50) { 2 })
    private val key = ByteArray(16) { 7 }

    @Volatile private var emptySegment = false

    @Volatile private var xhtmlSegment = false

    @Volatile private var htmlInit = false

    @Volatile private var htmlKey = false

    private lateinit var web: MockWebServer
    private val downloader = HlsDownloader(Http.newClient())
    private val requested = CopyOnWriteArrayList<String>()

    private val part: File get() = tmp.root.resolve("out.ts")
    private val metaFile: File get() =
        tmp.root
            .resolve("progress")
            .resolve("out.meta")
            .also { it.parentFile.mkdirs() }

    @Before
    fun setUp() {
        web =
            MockWebServer().apply {
                dispatcher =
                    object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            requested += request.path.orEmpty()
                            return when (request.path.orEmpty()) {
                                "/plain.m3u8" -> {
                                    MockResponse().setBody(
                                        "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n" +
                                            "#EXTINF:6.0,\nseg1.ts\n#EXTINF:6.0,\nseg2.ts\n#EXT-X-ENDLIST\n",
                                    )
                                }

                                "/secure.m3u8" -> {
                                    MockResponse().setBody(
                                        "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MAP:URI=\"init.mp4\"\n" +
                                            "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:6.0,\nseg0.ts\n" +
                                            "#EXTINF:6.0,\nseg1.ts\n#EXT-X-ENDLIST\n",
                                    )
                                }

                                "/init.mp4" -> {
                                    if (htmlInit) {
                                        MockResponse()
                                            .setHeader("Content-Type", "text/html; charset=utf-8")
                                            .setBody("<html><body>Please sign in</body></html>")
                                    } else {
                                        MockResponse().setBody(
                                            Buffer().write(
                                                byteArrayOf(
                                                    0,
                                                    0,
                                                    0,
                                                    24,
                                                    'f'.code.toByte(),
                                                    't'.code.toByte(),
                                                    'y'.code.toByte(),
                                                    'p'.code.toByte(),
                                                    'i'.code.toByte(),
                                                    's'.code.toByte(),
                                                    'o'.code.toByte(),
                                                    'm'.code.toByte(),
                                                ),
                                            ),
                                        )
                                    }
                                }

                                "/key.bin" -> {
                                    if (htmlKey) {
                                        MockResponse()
                                            .setHeader("Content-Type", "text/html; charset=utf-8")
                                            .setBody("<html>sign in</html>")
                                    } else {
                                        MockResponse().setBody(Buffer().write(key))
                                    }
                                }

                                "/seg0.ts" -> {
                                    MockResponse().setBody(Buffer().write(segBytes[0]))
                                }

                                "/seg1.ts" -> {
                                    when {
                                        emptySegment -> {
                                            MockResponse().setBody("")
                                        }

                                        xhtmlSegment -> {
                                            MockResponse()
                                                .setHeader("Content-Type", "application/xhtml+xml")
                                                .setBody("<html xmlns=\"http://www.w3.org/1999/xhtml\"/>")
                                        }

                                        else -> {
                                            MockResponse().setBody(Buffer().write(segBytes[1]))
                                        }
                                    }
                                }

                                "/seg2.ts" -> {
                                    MockResponse().setBody(Buffer().write(segBytes[2]))
                                }

                                else -> {
                                    MockResponse().setResponseCode(404)
                                }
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

    private fun params(path: String) =
        HlsDownloader.Params(
            playlistUrl = web.url(path).toString(),
            target = { FileTarget.open(part) },
            meta = metaFile,
            connections = 1,
        )

    private fun downloadFailsAsStreamError(path: String): Throwable? =
        runCatching { runBlocking { downloader.download(params(path)) { _, _, _ -> } } }.exceptionOrNull()

    @Test
    fun emptySegmentBodyFailsAsAStreamErrorAndKeepsResumeData() {
        emptySegment = true
        val error = downloadFailsAsStreamError("/plain.m3u8")
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertTrue("resume data must survive: the first piece was good", metaFile.exists())
        assertEquals("only the good first piece may be on disk", 50, part.readBytes().size)
    }

    @Test
    fun htmlInitSectionFailsBeforeAnySegmentIsJoined() {
        htmlInit = true
        val error = downloadFailsAsStreamError("/secure.m3u8")
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertFalse("a refused stream leaves no resume data", metaFile.exists())
        assertEquals("no segment bytes may be joined", 0L, part.length())
    }

    @Test
    fun xhtmlSegmentBodyIsRejectedLikeAnHtmlPage() {
        xhtmlSegment = true
        val error = downloadFailsAsStreamError("/plain.m3u8")
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertTrue("resume data must survive: the first piece was good", metaFile.exists())
        assertEquals("only the good first piece may be on disk", 50, part.readBytes().size)
    }

    @Test
    fun htmlKeyBodyIsRejectedForTheWrongSizeWithoutRetry() {
        htmlKey = true
        val error = downloadFailsAsStreamError("/secure.m3u8")
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertEquals("a wrong-sized key must not be refetched", 1, requested.count { it == "/key.bin" })
    }
}
