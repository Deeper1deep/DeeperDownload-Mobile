package com.deeper.download.engine

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.Random

/**
 * The connection drops after about 40% of a response. These tests prove what happens next, byte by byte:
 * the download continues from the saved byte when the server allows it, starts over cleanly when it cannot,
 * and always ends with a file whose SHA-256 equals the server's file.
 */
class ResumeAfterCutTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var web: MockWebServer
    private lateinit var files: TestFileServer
    private val downloader = SegmentedDownloader(Http.newClient())

    private fun bytes(n: Int, seed: Long) = ByteArray(n).also { Random(seed).nextBytes(it) }
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val out: File get() = tmp.root.resolve("f.bin")
    private val meta: File get() = tmp.root.resolve("progress").resolve("f.meta").also { it.parentFile?.mkdirs() }

    @Before
    fun setUp() {
        files = TestFileServer(bytes(4 * 1024 * 1024, seed = 11))
        web = MockWebServer().apply {
            dispatcher = files
            start()
        }
    }

    @After
    fun tearDown() = web.shutdown()

    private fun params(connections: Int) = SegmentedDownloader.Params(
        url = web.url("/file.bin").toString(),
        target = { FileTarget.open(out) },
        meta = meta,
        connections = connections,
    )

    private fun parseStart(range: String) = range.substringAfter("bytes=").substringBefore('-').toLong()
    private fun parseEnd(range: String) = range.substringAfter('-').toLong()

    @Test
    fun rangedServer_continuesFromTheSavedByte_notFromZero() = runBlocking {
        files.armCut(0.4)
        downloader.download(params(connections = 1)) { _, _, _ -> }

        assertEquals("the file must be identical", sha256(files.data), sha256(out.readBytes()))

        // Requests after the 1-byte probe, in order. The first one was cut, the second must continue.
        val real = files.ranges.filter { it != "bytes=0-0" }
        assertTrue("expected a retry after the cut: $real", real.size >= 2)
        val firstStart = parseStart(real[0])
        val firstLength = parseEnd(real[0]) - firstStart + 1
        val saved = files.cutBytes.get()
        assertEquals("the server delivered 40% of the first response", (firstLength * 0.4).toLong(), saved)
        assertEquals("the retry starts exactly at the saved byte", firstStart + saved, parseStart(real[1]))
        // The retry says which version it wants, so a changed file cannot be glued onto old bytes.
        assertTrue("If-Range was sent: ${files.ifRanges}", files.ifRanges.any { it == "\"v1\"" })
        // Only a small amount was downloaded twice: nothing close to the file size.
        val served = files.bodyBytesServed.get()
        assertTrue("served $served bytes for a ${files.data.size} byte file", served <= files.data.size + 1)
    }

    @Test
    fun serverWithoutRanges_restartsFromZeroAndSaysSo() = runBlocking {
        files.supportsRange = false
        files.armCut(0.4)

        // First attempt: the plain connection dies at 40% and the download reports the failure.
        val error = runCatching { downloader.download(params(connections = 8)) { _, _, _ -> } }.exceptionOrNull()
        assertNotNull("a cut on a server without ranges must be reported", error)
        assertTrue("got $error", error is java.io.IOException)
        val partial = files.cutBytes.get()
        assertTrue("some bytes were received", partial > 0)

        // Second attempt: no Range header can be honoured, so everything is fetched again.
        val servedBefore = files.bodyBytesServed.get()
        val result = downloader.download(params(connections = 8)) { _, _, _ -> }
        assertTrue("not resumable", !result.resumable)
        assertEquals(sha256(files.data), sha256(out.readBytes()))
        val afterCut = files.ranges.filter { it != "bytes=0-0" }
        assertTrue("no real range request was possible: $afterCut", afterCut.isEmpty() || afterCut.all { parseStart(it) == 0L })
        // Explicit proof of the restart: the second attempt delivered the whole file again.
        val servedSecondTime = files.bodyBytesServed.get() - servedBefore
        assertTrue("second attempt served $servedSecondTime bytes, expected the whole ${files.data.size}", servedSecondTime >= files.data.size)
    }

    @Test
    fun fileChangedOnTheServer_restartsCleanlyWithTheNewContent() = runBlocking {
        val newData = bytes(4 * 1024 * 1024 + 1234, seed = 77) // different content and different size
        files.armCut(0.4)
        files.onCut = {
            files.data = newData
            files.etag = "\"v2\""
        }
        downloader.download(params(connections = 1)) { _, _, _ -> }

        assertEquals("the result is the new file, not a mix of old and new", sha256(newData), sha256(out.readBytes()))
        assertEquals(newData.size.toLong(), out.length())
        assertTrue("the retry asked for the old version: ${files.ifRanges}", files.ifRanges.contains("\"v1\""))
    }
}
