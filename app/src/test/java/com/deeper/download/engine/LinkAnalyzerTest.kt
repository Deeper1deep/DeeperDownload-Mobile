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
import org.junit.Test

class LinkAnalyzerTest {
    private lateinit var web: MockWebServer
    private val pages = HashMap<String, MockResponse>()
    private val analyzer = LinkAnalyzer(Http.newClient())

    private fun url(path: String) = "http://127.0.0.1:${web.port}$path"

    private fun video(size: Int) = MockResponse()
        .setHeader("Content-Type", "video/mp4")
        .setBody(Buffer().write(ByteArray(size)))

    private fun html(body: String) = MockResponse()
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    @Before
    fun setUp() {
        web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    pages[request.path] ?: MockResponse().setResponseCode(404)
            }
            start()
        }
    }

    @After
    fun tearDown() {
        web.shutdown()
    }

    private fun analyzeError(path: String): AnalysisException =
        runCatching { runBlocking { analyzer.analyze(url(path)) } }.exceptionOrNull() as AnalysisException

    @Test
    fun directFileUsesTheServerName() = runBlocking {
        pages["/f.bin"] = MockResponse()
            .setHeader("Content-Type", "application/octet-stream")
            .setHeader("Content-Disposition", "attachment; filename=\"My Movie.mkv\"")
            .setHeader("Accept-Ranges", "bytes")
            .setBody(Buffer().write(ByteArray(1000)))
        val result = analyzer.analyze(url("/f.bin"))
        assertFalse(result.isPage)
        val c = result.candidates.single()
        assertEquals("My Movie.mkv", c.fileName)
        assertEquals(1000L, c.sizeBytes)
        assertTrue(c.announcesRanges)
    }

    @Test
    fun pageWithSeveralVideosListsThemLargestFirst() = runBlocking {
        pages["/page"] = html(
            """<meta property="og:video" content="/v/a.mp4"><video><source src="/v/b.mp4"></video>""",
        )
        pages["/v/a.mp4"] = video(2000)
        pages["/v/b.mp4"] = video(5000)
        val result = analyzer.analyze(url("/page"))
        assertTrue(result.isPage)
        assertEquals(listOf("b.mp4", "a.mp4"), result.candidates.map { it.fileName })
        assertEquals(listOf(5000L, 2000L), result.candidates.map { it.sizeBytes })
    }

    @Test
    fun singleVideoIsNamedAfterThePageTitle() = runBlocking {
        pages["/page"] = html(
            """<meta property="og:title" content="Cool Clip"><meta property="og:video" content="/v/12345">""",
        )
        pages["/v/12345"] = video(3000)
        val result = analyzer.analyze(url("/page"))
        assertEquals("Cool Clip.mp4", result.candidates.single().fileName)
    }

    @Test
    fun pageWithoutMediaIsReported() {
        pages["/page"] = html("<html><body>Nothing here</body></html>")
        assertEquals(AnalysisException.Kind.NO_MEDIA, analyzeError("/page").kind)
    }

    @Test
    fun embeddedPlayerPagesAreNotMistakenForFiles() {
        pages["/page"] = html("""<meta property="og:video" content="/embed/1">""")
        pages["/embed/1"] = html("<html>player</html>")
        assertEquals(AnalysisException.Kind.NO_MEDIA, analyzeError("/page").kind)
    }

    @Test
    fun streamingOnlyPagesAreExplained() {
        pages["/page"] = html("""<script>var s="https://cdn.example.com/live/index.m3u8";</script>""")
        assertEquals(AnalysisException.Kind.STREAM_ONLY, analyzeError("/page").kind)
    }

    @Test
    fun httpErrorsKeepTheirCode() {
        val e = analyzeError("/nothing-here")
        assertEquals(AnalysisException.Kind.HTTP, e.kind)
        assertEquals(404, e.httpCode)
    }

    @Test
    fun invalidLinksAreRejectedBeforeAnyRequest() {
        val e = runCatching { runBlocking { analyzer.analyze("not a link") } }.exceptionOrNull() as AnalysisException
        assertEquals(AnalysisException.Kind.INVALID_LINK, e.kind)
    }
}
