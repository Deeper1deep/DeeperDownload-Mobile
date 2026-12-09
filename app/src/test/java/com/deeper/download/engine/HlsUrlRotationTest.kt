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
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servers that sign their piece addresses hand out a fresh signature on every playlist
 * fetch. These tests cover the two ways that used to start a stream download over from
 * zero: resume data keyed to an exact signed URL, and a piece address expiring while the
 * download runs.
 */
class HlsUrlRotationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pieceCount = 12
    private val pieces = (0 until pieceCount).map { i -> ByteArray(40_000).also { Random(i.toLong()).nextBytes(it) } }
    private val requested = CopyOnWriteArrayList<String>()
    private val servedCount = AtomicInteger(0)

    /** The signature the current playlist hands out; pieces signed otherwise get a 403. */
    @Volatile private var token = 0
    /** When true, the token rotates once [rotateAfter] pieces have been served. */
    @Volatile private var rotateAfter = Int.MAX_VALUE
    @Volatile private var rotated = false
    @Volatile private var pieceDelayMs = 0L

    private lateinit var web: MockWebServer
    private val downloader = HlsDownloader(Http.newClient())

    private val part get() = tmp.root.resolve("out.ts")
    private val metaFile get() = tmp.root.resolve("progress").resolve("out.meta").also { it.parentFile.mkdirs() }

    private fun playlistText(tok: Int) = buildString {
        append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n")
        for (i in 0 until pieceCount) append("#EXTINF:6.0,\nseg$i.ts?tok=$tok\n")
        append("#EXT-X-ENDLIST\n")
    }

    private val piecePath = Regex("^/seg(\\d+)\\.ts\\?tok=(\\d+)$")

    @Before
    fun setUp() {
        web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    requested += path
                    if (path == "/index.m3u8") return MockResponse().setBody(playlistText(token))
                    val m = piecePath.matchEntire(path) ?: return MockResponse().setResponseCode(404)
                    val index = m.groupValues[1].toInt()
                    val signed = m.groupValues[2].toInt()
                    if (signed != token) return MockResponse().setResponseCode(403)
                    val served = servedCount.incrementAndGet()
                    if (!rotated && served >= rotateAfter) {
                        rotated = true
                        token++
                    }
                    return MockResponse()
                        .setBody(Buffer().write(pieces[index]))
                        .setBodyDelay(pieceDelayMs, TimeUnit.MILLISECONDS)
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    private fun params(connections: Int = 2) = HlsDownloader.Params(
        playlistUrl = web.url("/index.m3u8").toString(),
        target = { FileTarget.open(part) },
        meta = metaFile,
        connections = connections,
    )

    private fun joined() = pieces.fold(ByteArray(0)) { a, b -> a + b }

    @Test
    fun resumeSurvivesReSignedPieceAddresses() = runBlocking {
        pieceDelayMs = 250
        val p = params()
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1100)
        withTimeout(4000) { job.cancelAndJoin() }
        assertTrue("a pause leaves resume data", metaFile.exists())

        // The server re-signs every playlist fetch now: the exact addresses
        // the resume data holds are dead.
        token++
        pieceDelayMs = 0
        requested.clear()
        downloader.download(p) { _, _, _ -> }

        assertArrayEquals(joined(), part.readBytes())
        assertFalse("piece 0 was fetched again", requested.any { it.startsWith("/seg0.ts") })
        assertFalse("resume data is removed after completion", metaFile.exists())
    }

    @Test
    fun expiredPieceAddressesAreRefreshedMidDownload() = runBlocking {
        rotateAfter = 4
        downloader.download(params()) { _, _, _ -> }

        assertArrayEquals(joined(), part.readBytes())
        assertTrue("the playlist was re-fetched for fresh addresses", requested.count { it == "/index.m3u8" } >= 2)
        assertFalse("resume data is removed after completion", metaFile.exists())
    }

    @Test
    fun versionOneResumeDataStillCountsWhenTheAddressIsUnchanged() = runBlocking {
        pieceDelayMs = 250
        val p = params()
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1100)
        withTimeout(4000) { job.cancelAndJoin() }
        assertTrue("a pause leaves resume data", metaFile.exists())

        // Rewrite the resume data in the previous version's shape.
        val saved = JSONObject(metaFile.readText())
        val v1 = JSONObject()
            .put("v", 1)
            .put("count", pieceCount)
            .put("first", web.url("/seg0.ts?tok=0").toString())
            .put("next", saved.getInt("next"))
            .put("offset", saved.getLong("offset"))
        metaFile.writeText(v1.toString())

        pieceDelayMs = 0
        requested.clear()
        downloader.download(p) { _, _, _ -> }

        assertArrayEquals(joined(), part.readBytes())
        assertFalse("piece 0 was fetched again", requested.any { it.startsWith("/seg0.ts") })
    }

    @Test
    fun aDifferentStreamNeverResumes() = runBlocking {
        pieceDelayMs = 250
        val p = params()
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1100)
        withTimeout(4000) { job.cancelAndJoin() }

        // The saved file is kept, but the playlist now describes a longer
        // stream: resuming into it would corrupt the join.
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requested += path
                if (path == "/index.m3u8") {
                    return MockResponse().setBody(buildString {
                        append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n")
                        for (i in 0 until pieceCount + 2) append("#EXTINF:6.0,\nseg${i % pieceCount}.ts?tok=0\n")
                        append("#EXT-X-ENDLIST\n")
                    })
                }
                val m = piecePath.matchEntire(path) ?: return MockResponse().setResponseCode(404)
                return MockResponse().setBody(Buffer().write(pieces[m.groupValues[1].toInt()]))
            }
        }

        pieceDelayMs = 0
        requested.clear()
        downloader.download(p) { _, _, _ -> }
        assertTrue("a changed stream restarts from the first piece", requested.any { it.startsWith("/seg0.ts") })
    }

    @Test
    fun fingerprintsIgnoreQueryTokensOnly() {
        fun media(token: String, sequence: String = "", durations: List<Double> = listOf(6.0, 6.0, 4.5)) =
            HlsPlaylist.parse(
                buildString {
                    append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n$sequence")
                    durations.forEachIndexed { i, d ->
                        append("#EXTINF:$d,\nhttps://cdn.example.com/v/seg$i.ts?tok=$token\n")
                    }
                    append("#EXT-X-ENDLIST\n")
                },
                "https://cdn.example.com/v/index.m3u8",
            ) as HlsPlaylist.Media

        val a = media("AAA")
        assertEquals("re-signing changes nothing", HlsDownloader.streamFingerprint(a), HlsDownloader.streamFingerprint(media("BBB")))
        assertNotEquals("another duration", HlsDownloader.streamFingerprint(a), HlsDownloader.streamFingerprint(media("AAA", durations = listOf(6.0, 6.0, 4.4))))
        assertNotEquals("another piece count", HlsDownloader.streamFingerprint(a), HlsDownloader.streamFingerprint(media("AAA", durations = listOf(6.0, 6.0))))
        assertNotEquals(
            "another sequence",
            HlsDownloader.streamFingerprint(a),
            HlsDownloader.streamFingerprint(media("AAA", sequence = "#EXT-X-MEDIA-SEQUENCE:9\n")),
        )
        assertTrue(HlsDownloader.sameStream(a, media("BBB")))
        assertFalse(HlsDownloader.sameStream(a, media("AAA", durations = listOf(6.0, 6.0))))
    }

    @Test
    fun fingerprintsNoticeADifferentPiecePath() {
        fun media(dir: String) = HlsPlaylist.parse(
            "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nhttps://cdn.example.com/$dir/seg0.ts?tok=A\n#EXT-X-ENDLIST\n",
            "https://cdn.example.com/index.m3u8",
        ) as HlsPlaylist.Media

        assertNotEquals("another directory", HlsDownloader.streamFingerprint(media("v1")), HlsDownloader.streamFingerprint(media("v2")))
        assertEquals(HlsDownloader.streamFingerprint(media("v1")), HlsDownloader.streamFingerprint(media("v1")))
    }
}
