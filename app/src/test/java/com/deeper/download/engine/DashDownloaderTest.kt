package com.deeper.download.engine

import com.deeper.download.core.dashChoices
import com.deeper.download.core.parseDashManifest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

class DashDownloaderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val requested = Collections.synchronizedList(ArrayList<String>())

    @Volatile
    private var missing: String? = null

    private val manifest = """
        <MPD type="static" mediaPresentationDuration="PT40S"><Period>
          <AdaptationSet mimeType="video/mp4">
            <SegmentTemplate media="v${'$'}Number${'$'}" initialization="vi" duration="4"/>
            <Representation id="v" bandwidth="800000" height="720"/>
          </AdaptationSet>
        </Period></MPD>
    """.trimIndent()

    private val expected = (listOf("vi") + (1..10).map { "v$it" }).joinToString("") { "[$it]" }.toByteArray()

    private fun start(): Pair<String, String> {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.path!!.removePrefix("/")
                requested += name
                return when (name) {
                    "m.mpd" -> MockResponse().setBody(manifest)
                    missing -> MockResponse().setResponseCode(404)
                    else -> MockResponse().setBody("[$name]")
                }
            }
        }
        server.start()
        val url = server.url("/m.mpd").toString()
        return url to dashChoices(parseDashManifest(manifest, url)!!).single().key
    }

    @After
    fun stop() = server.shutdown()

    @Test
    fun segmentsAreJoinedInOrderAndAFailedRunResumes() = runBlocking {
        val (url, key) = start()
        val downloader = DashDownloader(Http.newClient())
        val params = DashDownloader.Params(url, key, folder.newFolder(), connections = 4)

        missing = "v8"
        val failure = runCatching { downloader.download(params) { _, _, _ -> } }.exceptionOrNull()
        assertEquals(404, (failure as SegmentedDownloader.HttpStatusException).code)

        missing = null
        requested.clear()
        val result = downloader.download(params) { _, _, _ -> }
        assertArrayEquals(expected, result.video!!.readBytes())
        // Segments already on disk are not fetched again.
        assertEquals(false, "v3" in requested)
        assertEquals(true, "v8" in requested)
    }

    @Test
    fun aQualityThatDisappearedIsReported() {
        val (url, _) = start()
        val params = DashDownloader.Params(url, "dash:other|", folder.newFolder(), connections = 2)
        assertThrows(DashDownloader.QualityGone::class.java) {
            runBlocking { DashDownloader(Http.newClient()).download(params) { _, _, _ -> } }
        }
    }
}
