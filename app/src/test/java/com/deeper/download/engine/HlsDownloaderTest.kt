package com.deeper.download.engine

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pieceCount = 12
    private val pieces = (0 until pieceCount).map { i -> ByteArray(40_000).also { Random(i.toLong()).nextBytes(it) } }
    private val key = ByteArray(16).also { Random(99).nextBytes(it) }
    private val requested = CopyOnWriteArrayList<String>()

    @Volatile private var playlist: String = ""
    @Volatile private var served: List<ByteArray> = pieces
    @Volatile private var pieceDelayMs = 0L
    /** When >= 0, that segment is served as a 10-byte body declaring Content-Length 100 (a truncated segment, D06). */
    @Volatile private var truncatedSegment = -1
    /** When true, that segment is served as an HTML error page with a 200 status (D06). */
    @Volatile private var htmlSegment = -1

    private lateinit var web: MockWebServer
    private val downloader = HlsDownloader(Http.newClient())

    private val part: File get() = tmp.root.resolve("out.ts")
    private val metaFile: File get() = tmp.root.resolve("progress").resolve("out.meta").also { it.parentFile.mkdirs() }

    private fun mediaPlaylist(extra: String = "", ended: Boolean = true) = buildString {
        append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n$extra")
        for (i in 0 until pieceCount) append("#EXTINF:6.0,\nseg$i.ts\n")
        if (ended) append("#EXT-X-ENDLIST\n")
    }

    @Before
    fun setUp() {
        playlist = mediaPlaylist()
        web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    requested += path
                    return when {
                        path == "/index.m3u8" -> MockResponse().setBody(playlist)
                        path == "/master.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\nlow.m3u8\n" +
                                "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720\nindex.m3u8\n",
                        )
                        path == "/key.bin" -> MockResponse().setBody(Buffer().write(key))
                        // An fMP4 init section: size + `ftyp` at offset 4 (D29 sniffing).
                        path == "/init.mp4" -> MockResponse().setBody(
                            Buffer().write(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())),
                        )
                        path == "/nested.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\ninner.m3u8\n",
                        )
                        path == "/inner.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\nlow2.m3u8\n" +
                                "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720\nhigh2.m3u8\n",
                        )
                        path == "/low2.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nlow2seg.ts\n#EXT-X-ENDLIST\n",
                        )
                        path == "/high2.m3u8" -> MockResponse().setBody(
                            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nhigh2seg.ts\n#EXT-X-ENDLIST\n",
                        )
                        path == "/low2seg.ts" -> MockResponse().setBody("LOW")
                        path == "/high2seg.ts" -> MockResponse().setBody("HIGH")
                        path.startsWith("/seg") -> {
                            val i = path.removePrefix("/seg").removeSuffix(".ts").toInt()
                            when {
                                i == htmlSegment -> MockResponse()
                                    .setHeader("Content-Type", "text/html; charset=utf-8")
                                    .setBody("<html><body>Please sign in</body></html>")
                                i == truncatedSegment -> MockResponse()
                                    .setBody(Buffer().write(ByteArray(10) { 9 }))
                                    .setHeader("Content-Length", "100")
                                    .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
                                else -> MockResponse().setBody(Buffer().write(served[i])).setBodyDelay(pieceDelayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                            }
                        }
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

    private fun params(path: String = "/index.m3u8", connections: Int = 3, preferredVariantUrl: String? = null) = HlsDownloader.Params(
        playlistUrl = web.url(path).toString(),
        target = { FileTarget.open(part) },
        meta = metaFile,
        connections = connections,
        preferredVariantUrl = preferredVariantUrl,
    )

    private fun joined(list: List<ByteArray>) = list.fold(ByteArray(0)) { a, b -> a + b }

    @Test
    fun joinsThePiecesInOrder() = runBlocking {
        var lastDone = 0L
        val result = downloader.download(params()) { done, _, _ -> lastDone = done }
        assertArrayEquals(joined(pieces), part.readBytes())
        assertEquals(joined(pieces).size.toLong(), result.totalBytes)
        assertEquals(result.totalBytes, lastDone)
        assertFalse("resume data is removed", metaFile.exists())
        assertEquals("only the output file remains", listOf(part), tmp.root.walkTopDown().filter { it.isFile }.toList())
    }

    @Test
    fun picksTheBestQualityWhenGivenAMasterPlaylist() = runBlocking {
        downloader.download(params(path = "/master.m3u8")) { _, _, _ -> }
        assertArrayEquals(joined(pieces), part.readBytes())
        assertFalse(requested.contains("/low.m3u8"))
    }

    @Test
    fun decryptsAes128Pieces() = runBlocking {
        playlist = mediaPlaylist(extra = "#EXT-X-MEDIA-SEQUENCE:7\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n")
        // Without an IV in the playlist, the vector is the piece's sequence number.
        served = pieces.mapIndexed { i, plain ->
            val iv = ByteArray(16).also { it[15] = (7 + i).toByte() }
            Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                doFinal(plain)
            }
        }
        downloader.download(params()) { _, _, _ -> }
        assertArrayEquals(joined(pieces), part.readBytes())
    }

    @Test
    fun resumesFromTheNextPieceOnTheSameFile() = runBlocking {
        pieceDelayMs = 250
        val p = params(connections = 2)
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1100)
        withTimeout(4000) { job.cancelAndJoin() }
        assertTrue("a pause leaves resume data", metaFile.exists())
        assertTrue("resume data is tiny", metaFile.length() < 1024)

        pieceDelayMs = 0
        requested.clear()
        downloader.download(p) { _, _, _ -> }

        assertArrayEquals(joined(pieces), part.readBytes())
        val fetchedAgain = requested.count { it.startsWith("/seg") }
        assertTrue("fetched $fetchedAgain of $pieceCount pieces again", fetchedAgain < pieceCount)
    }

    @Test
    fun liveStreamsAreRefused() {
        playlist = mediaPlaylist(ended = false)
        val error = runCatching { runBlocking { downloader.download(params()) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertFalse("nothing is created for a refused stream", part.exists())
    }

    @Test
    fun missingPlaylistIsAnHttpError() {
        val error = runCatching { runBlocking { downloader.download(params(path = "/nope.m3u8")) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is SegmentedDownloader.HttpStatusException)
    }

    @Test
    fun theVectorComesFromThePlaylistWhenItGivesOne() {
        val p = HlsPlaylist.parse(
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\",IV=0xAB\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST",
            "https://x.example.com/p.m3u8",
        ) as HlsPlaylist.Media
        val iv = HlsDownloader.ivFor(p, 0)
        assertEquals(0xAB.toByte(), iv[15])
        assertEquals(0.toByte(), iv[0])
    }

    @Test
    fun htmlSegmentBodyFailsAsAStreamErrorNotACompletedFile() {
        htmlSegment = 0
        val error = runCatching { runBlocking { downloader.download(params()) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is HlsDownloader.UnsupportedStreamException)
        assertTrue("an HTML error page must not look like a finished download", part.readBytes().size < joined(pieces).size)
    }

    @Test
    fun truncatedSegmentFailsAndKeepsResumeData() {
        truncatedSegment = 5
        val error = runCatching { runBlocking { downloader.download(params()) { _, _, _ -> } } }.exceptionOrNull()
        // OkHttp itself rejects a body shorter than its Content-Length (an IOException);
        // the validator covers the cases it cannot see.
        assertTrue("got $error", error is java.io.IOException)
        assertTrue("resume data must survive a validation failure", metaFile.exists())
        assertTrue("the output must not be the full join", part.readBytes().size < joined(pieces).size)
    }

    @Test
    fun ivRotationDecryptsEachPieceWithItsOwnVector() = runBlocking {
        val half = pieceCount / 2
        val playlistText = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x00000000000000000000000000000001\n")
            for (i in 0 until half) append("#EXTINF:6.0,\nseg$i.ts\n")
            append("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x00000000000000000000000000000002\n")
            for (i in half until pieceCount) append("#EXTINF:6.0,\nseg$i.ts\n")
            append("#EXT-X-ENDLIST\n")
        }
        playlist = playlistText
        served = pieces.mapIndexed { i, plain ->
            val iv = ByteArray(16).also { it[15] = if (i < half) 1 else 2 }
            Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                doFinal(plain)
            }
        }
        downloader.download(params()) { _, _, _ -> }
        assertArrayEquals(joined(pieces), part.readBytes())
    }

    @Test
    fun nestedMasterHonoursTheChosenVariantUrl() = runBlocking {
        val preferred = web.url("/low2.m3u8").toString()
        downloader.download(params(path = "/nested.m3u8", preferredVariantUrl = preferred)) { _, _, _ -> }
        assertArrayEquals("LOW".toByteArray(), part.readBytes())
        assertFalse("the high nested variant must not be fetched", requested.contains("/high2.m3u8"))
    }

    @Test
    fun sniffHlsContainerReadsOnlyTheFirstBytes() {
        assertEquals(
            "mp4",
            HlsDownloader.sniffHlsContainer(
                byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()),
            ),
        )
        assertEquals("ts", HlsDownloader.sniffHlsContainer(byteArrayOf(0x47, 0, 1, 2)))
        assertNull(HlsDownloader.sniffHlsContainer(byteArrayOf(1, 2, 3)))
        assertNull(HlsDownloader.sniffHlsContainer(byteArrayOf()))
        assertNull(HlsDownloader.sniffHlsContainer(byteArrayOf(0, 0, 0)))
    }

    @Test
    fun observedExtensionIsTsWhenSegmentsStartWithTheSyncByte() = runBlocking {
        served = pieces.mapIndexed { i, p -> if (i == 0) p.copyOf().also { it[0] = 0x47 } else p }
        val result = downloader.download(params()) { _, _, _ -> }
        assertEquals("ts", result.observedExtension)
        assertEquals(joined(pieces).size.toLong(), result.totalBytes)
    }

    @Test
    fun observedExtensionIsMp4WhenTheInitSectionCarriesFtyp() = runBlocking {
        playlist = mediaPlaylist(extra = "#EXT-X-MAP:URI=\"init.mp4\"\n")
        val result = downloader.download(params()) { _, _, _ -> }
        assertEquals("mp4", result.observedExtension)
    }
}
