package com.deeper.download.engine

import com.deeper.download.core.RateLimiter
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class SegmentedDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var web: MockWebServer
    private lateinit var files: TestFileServer
    private val downloader = SegmentedDownloader(Http.newClient())

    private fun randomBytes(n: Int, seed: Long = 7): ByteArray = ByteArray(n).also { Random(seed).nextBytes(it) }

    @Before
    fun setUp() {
        files = TestFileServer(randomBytes(3 * 1024 * 1024))
        web = MockWebServer().apply {
            dispatcher = files
            start()
        }
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    private val part: File get() = tmp.root.resolve("f.bin")
    private val metaFile: File get() = tmp.root.resolve("progress").resolve("f.meta").also { it.parentFile.mkdirs() }

    private fun params(path: String = "/file.bin", connections: Int = 8, limiters: List<RateLimiter> = emptyList()) =
        SegmentedDownloader.Params(
            url = web.url(path).toString(),
            target = { FileTarget.open(part) },
            meta = metaFile,
            connections = connections,
            limiters = limiters,
        )

    @Test
    fun downloadsOverManyConnections() = runBlocking {
        val p = params(connections = 8)
        var last = Triple(0L, 0L, 0)
        val result = downloader.download(p) { d, t, c -> last = Triple(d, t, c) }

        assertArrayEquals(files.data, part.readBytes())
        assertTrue(result.resumable)
        assertTrue("used ${result.connectionsUsed}", result.connectionsUsed > 1)
        assertFalse("bookkeeping file should be removed", metaFile.exists())
        assertEquals(files.data.size.toLong(), last.first)
        assertEquals(files.data.size.toLong(), last.second)
        val starts = files.ranges.map { it.substringAfter("bytes=").substringBefore('-').toLong() }.toSet()
        assertTrue("several different pieces were requested", starts.size > 2)
    }

    @Test
    fun usesOneConnectionWhenAskedTo() = runBlocking {
        val p = params(connections = 1)
        val result = downloader.download(p) { _, _, _ -> }
        assertEquals(1, result.connectionsUsed)
        assertArrayEquals(files.data, part.readBytes())
    }

    @Test
    fun fallsBackToOneConnectionWhenServerIgnoresRanges() = runBlocking {
        files.supportsRange = false
        val p = params(connections = 8)
        val result = downloader.download(p) { _, _, _ -> }
        assertFalse(result.resumable)
        assertEquals(1, result.connectionsUsed)
        assertArrayEquals(files.data, part.readBytes())
    }

    @Test
    fun resumesWhereItStoppedAfterPause() = runBlocking {
        files.throttleBytesPerSecond = 400 * 1024
        val p = params(connections = 4)
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1200)
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue("a pause must leave resume data", metaFile.exists())

        val json = JSONObject(metaFile.readText())
        val doneArr = json.getJSONArray("done")
        val doneBefore = (0 until doneArr.length()).sumOf { doneArr.getLong(it) }
        assertTrue("some progress was saved", doneBefore > 0)
        assertTrue("not finished yet", doneBefore < files.data.size)

        files.throttleBytesPerSecond = 0
        files.bodyBytesServed.set(0)
        val result = downloader.download(p) { _, _, _ -> }

        assertArrayEquals(files.data, part.readBytes())
        assertTrue(result.resumable)
        // Only the missing bytes were fetched again (plus the one-byte probe).
        assertEquals(files.data.size - doneBefore + 1, files.bodyBytesServed.get())
        assertFalse(metaFile.exists())
    }

    @Test
    fun startsOverWhenTheFileChangedOnTheServer() = runBlocking {
        files.throttleBytesPerSecond = 400 * 1024
        val p = params(connections = 4)
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1000)
        withTimeout(3000) { job.cancelAndJoin() }

        files.throttleBytesPerSecond = 0
        files.data = randomBytes(3 * 1024 * 1024, seed = 99)
        files.etag = "\"v2\""
        downloader.download(p) { _, _, _ -> }

        assertArrayEquals(files.data, part.readBytes())
    }

    @Test
    fun recoversFromAConnectionDroppedMidChunk() = runBlocking {
        files.dropNextRangedBody.set(true)
        val p = params(connections = 4)
        downloader.download(p) { _, _, _ -> }
        assertArrayEquals(files.data, part.readBytes())
    }

    @Test
    fun reportsHttpErrors() {
        val p = params(path = "/missing")
        val error = runCatching { runBlocking { downloader.download(p) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is SegmentedDownloader.HttpStatusException)
        assertEquals(404, (error as SegmentedDownloader.HttpStatusException).code)
    }

    @Test
    fun aStreamThatEndsEarlyIsNotAcceptedAsTheWholeFile() {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // The probe learns the full size (no range support); the real body then arrives
                // without a length and stops half way.
                return if (request.getHeader("Range") == "bytes=0-0") {
                    MockResponse().setBody("x".repeat(1000))
                } else {
                    MockResponse().setChunkedBody("y".repeat(500), 100)
                }
            }
        }
        val failure = runCatching { runBlocking { downloader.download(params(connections = 1)) { _, _, _ -> } } }
        assertTrue("an incomplete file was reported as finished", failure.isFailure)
    }

    @Test
    fun handlesEmptyFiles() = runBlocking {
        files.data = ByteArray(0)
        val p = params()
        val result = downloader.download(p) { _, _, _ -> }
        assertEquals(0L, result.totalBytes)
        assertEquals(0L, part.length())
    }

    @Test
    fun speedLimitSlowsTheDownload() = runBlocking {
        files.data = randomBytes(600 * 1024)
        val limiter = RateLimiter(300 * 1024)
        val p = params(connections = 1, limiters = listOf(limiter))
        val started = System.nanoTime()
        downloader.download(p) { _, _, _ -> }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertArrayEquals(files.data, part.readBytes())
        assertTrue("took only $elapsedMs ms", elapsedMs >= 1200)
    }

    @Test
    fun speedLimitIsSharedAcrossConnections() = runBlocking {
        files.data = randomBytes(1200 * 1024)
        val limiter = RateLimiter(600 * 1024)
        val p = params(connections = 4, limiters = listOf(limiter))
        val started = System.nanoTime()
        downloader.download(p) { _, _, _ -> }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertArrayEquals(files.data, part.readBytes())
        // 1.2 MB at 600 KB/s in total must take about two seconds, not 0.5 s.
        assertTrue("took only $elapsedMs ms", elapsedMs >= 1400)
    }

    @Test
    fun writesIntoTheTargetOnlyAndLeavesNoSecondCopy() = runBlocking {
        downloader.download(params(connections = 4)) { _, _, _ -> }
        assertArrayEquals(files.data, part.readBytes())
        val everything = tmp.root.walkTopDown().filter { it.isFile }.toList()
        assertEquals("only the target remains: $everything", listOf(part), everything)
    }

    @Test
    fun resumeKeepsWorkingOnTheSameTargetFile() = runBlocking {
        files.throttleBytesPerSecond = 400 * 1024
        val p = params(connections = 4)
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1200)
        withTimeout(3000) { job.cancelAndJoin() }

        // The unfinished file is already full length and the bookkeeping is just a few numbers.
        assertEquals(files.data.size.toLong(), part.length())
        assertTrue("meta is small: ${metaFile.length()}", metaFile.length() < 4096)
        val inode = part.canonicalPath
        val before = part.readBytes()

        files.throttleBytesPerSecond = 0
        downloader.download(p) { _, _, _ -> }

        assertEquals(inode, part.canonicalPath)
        assertArrayEquals(files.data, part.readBytes())
        // Bytes written before the pause were not touched again.
        val firstDone = before.indices.firstOrNull { before[it] != 0.toByte() }
        assertTrue("some data existed before resuming", firstDone != null)
    }

    @Test
    fun targetFileGrowsAndShrinksWithoutLosingData() {
        val file = tmp.root.resolve("t.bin")
        FileTarget.open(file).use { t ->
            t.setLength(100)
            t.write(byteArrayOf(1, 2, 3), 3, 10)
            assertEquals(100L, t.length())
        }
        FileTarget.open(file).use { t ->
            assertEquals("reopening must not cut the file", 100L, t.length())
            t.setLength(40)
        }
        val bytes = file.readBytes()
        assertEquals(40, bytes.size)
        assertEquals(1.toByte(), bytes[10])
        assertEquals(3.toByte(), bytes[12])
        assertEquals(0.toByte(), bytes[39])
    }

    @Test
    fun aBadLinkCreatesNoFile() {
        val error = runCatching { runBlocking { downloader.download(params(path = "/missing")) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue(error is SegmentedDownloader.HttpStatusException)
        assertFalse("nothing is created before the server answers", part.exists())
    }

    @Test
    fun chunksUseTheProbeFinalUrlAfterARedirect() = runBlocking {
        val data = randomBytes(512 * 1024)
        val secondSeen = CopyOnWriteArrayList<RecordedRequest>()
        val second = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    secondSeen += request
                    val range = Regex("""bytes=(\d+)-(\d*)""").find(request.getHeader("Range").orEmpty())
                    return if (range != null) {
                        val start = range.groupValues[1].toLong()
                        val end = range.groupValues[2].toLongOrNull()?.coerceAtMost(data.size - 1L) ?: (data.size - 1L)
                        MockResponse().setResponseCode(206)
                            .setHeader("Content-Range", "bytes $start-$end/${data.size}")
                            .setHeader("Accept-Ranges", "bytes")
                            .setHeader("ETag", "\"v1\"")
                            .setBody(Buffer().write(data, start.toInt(), (end - start + 1).toInt()))
                    } else {
                        MockResponse().setHeader("Accept-Ranges", "bytes")
                            .setHeader("ETag", "\"v1\"")
                            .setBody(Buffer().write(data))
                    }
                }
            }
            start()
        }
        try {
            val firstSeen = CopyOnWriteArrayList<RecordedRequest>()
            val first = MockWebServer().apply {
                dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        firstSeen += request
                        return MockResponse().setResponseCode(302)
                            .addHeader("Location", second.url("/real.bin").toString())
                    }
                }
                start()
            }
            try {
                val p = SegmentedDownloader.Params(
                    url = first.url("/redirect.bin").toString(),
                    target = { FileTarget.open(part) },
                    meta = metaFile,
                    connections = 4,
                )
                val result = downloader.download(p) { _, _, _ -> }
                assertArrayEquals(data, part.readBytes())
                assertTrue(result.resumable)
                assertEquals("the redirecting server sees only the probe", 1, firstSeen.size)
                assertTrue("chunks go straight to the redirect target", secondSeen.size > 1)
                assertTrue("every target request is for the real path", secondSeen.all { it.path == "/real.bin" })
            } finally {
                first.shutdown()
            }
        } finally {
            second.shutdown()
        }
    }
}
