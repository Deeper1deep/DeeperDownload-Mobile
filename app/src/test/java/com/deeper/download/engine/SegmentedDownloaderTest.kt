package com.deeper.download.engine

import com.deeper.download.core.RateLimiter
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockWebServer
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
import java.util.Random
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

    private fun params(path: String = "/file.bin", connections: Int = 8, limiters: List<RateLimiter> = emptyList()) =
        SegmentedDownloader.Params(
            url = web.url(path).toString(),
            part = tmp.root.resolve("f.part"),
            meta = tmp.root.resolve("f.meta"),
            connections = connections,
            limiters = limiters,
        )

    @Test
    fun downloadsOverManyConnections() = runBlocking {
        val p = params(connections = 8)
        var last = Triple(0L, 0L, 0)
        val result = downloader.download(p) { d, t, c -> last = Triple(d, t, c) }

        assertArrayEquals(files.data, p.part.readBytes())
        assertTrue(result.resumable)
        assertTrue("used ${result.connectionsUsed}", result.connectionsUsed > 1)
        assertFalse("bookkeeping file should be removed", p.meta.exists())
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
        assertArrayEquals(files.data, p.part.readBytes())
    }

    @Test
    fun fallsBackToOneConnectionWhenServerIgnoresRanges() = runBlocking {
        files.supportsRange = false
        val p = params(connections = 8)
        val result = downloader.download(p) { _, _, _ -> }
        assertFalse(result.resumable)
        assertEquals(1, result.connectionsUsed)
        assertArrayEquals(files.data, p.part.readBytes())
    }

    @Test
    fun resumesWhereItStoppedAfterPause() = runBlocking {
        files.throttleBytesPerSecond = 400 * 1024
        val p = params(connections = 4)
        val job = async(start = CoroutineStart.UNDISPATCHED) { downloader.download(p) { _, _, _ -> } }
        delay(1200)
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue("a pause must leave resume data", p.meta.exists())

        val json = JSONObject(p.meta.readText())
        val doneArr = json.getJSONArray("done")
        val doneBefore = (0 until doneArr.length()).sumOf { doneArr.getLong(it) }
        assertTrue("some progress was saved", doneBefore > 0)
        assertTrue("not finished yet", doneBefore < files.data.size)

        files.throttleBytesPerSecond = 0
        files.bodyBytesServed.set(0)
        val result = downloader.download(p) { _, _, _ -> }

        assertArrayEquals(files.data, p.part.readBytes())
        assertTrue(result.resumable)
        // Only the missing bytes were fetched again (plus the one-byte probe).
        assertEquals(files.data.size - doneBefore + 1, files.bodyBytesServed.get())
        assertFalse(p.meta.exists())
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

        assertArrayEquals(files.data, p.part.readBytes())
    }

    @Test
    fun recoversFromAConnectionDroppedMidChunk() = runBlocking {
        files.dropNextRangedBody.set(true)
        val p = params(connections = 4)
        downloader.download(p) { _, _, _ -> }
        assertArrayEquals(files.data, p.part.readBytes())
    }

    @Test
    fun reportsHttpErrors() {
        val p = params(path = "/missing")
        val error = runCatching { runBlocking { downloader.download(p) { _, _, _ -> } } }.exceptionOrNull()
        assertTrue("got $error", error is SegmentedDownloader.HttpStatusException)
        assertEquals(404, (error as SegmentedDownloader.HttpStatusException).code)
    }

    @Test
    fun handlesEmptyFiles() = runBlocking {
        files.data = ByteArray(0)
        val p = params()
        val result = downloader.download(p) { _, _, _ -> }
        assertEquals(0L, result.totalBytes)
        assertEquals(0L, p.part.length())
    }

    @Test
    fun speedLimitSlowsTheDownload() = runBlocking {
        files.data = randomBytes(600 * 1024)
        val limiter = RateLimiter(300 * 1024)
        val p = params(connections = 1, limiters = listOf(limiter))
        val started = System.nanoTime()
        downloader.download(p) { _, _, _ -> }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertArrayEquals(files.data, p.part.readBytes())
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
        assertArrayEquals(files.data, p.part.readBytes())
        // 1.2 MB at 600 KB/s in total must take about two seconds, not 0.5 s.
        assertTrue("took only $elapsedMs ms", elapsedMs >= 1400)
    }
}
