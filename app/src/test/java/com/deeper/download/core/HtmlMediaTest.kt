package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlMediaTest {
    private val html = """
        <html><head><title>Fallback &amp; Title</title>
        <meta property="og:title" content="Great &quot;Video&quot;">
        <meta property="og:video:secure_url" content="https://cdn.example.com/v/a.mp4?token=1&amp;x=2">
        </head><body>
        <video src="/media/b.webm"></video>
        <video><source src='c.mp4' type='video/mp4'></video>
        <a href="//static.example.com/d.mp3">audio</a>
        <a href="/page.html">not media</a>
        <script>var cfg={"url":"https:\/\/cdn.example.com\/e.mp4"}; var hls="https://cdn.example.com/live/index.m3u8";</script>
        </body></html>
    """.trimIndent()

    private val page = HtmlMedia.parse(html, "https://example.com/watch/1")

    @Test
    fun findsMediaLinksInOrderWithoutDuplicates() {
        assertEquals(
            listOf(
                "https://cdn.example.com/v/a.mp4?token=1&x=2",
                "https://example.com/media/b.webm",
                "https://example.com/watch/c.mp4",
                "https://static.example.com/d.mp3",
                "https://cdn.example.com/e.mp4",
            ),
            page.urls,
        )
    }

    @Test
    fun separatesStreamingPlaylists() {
        assertEquals(listOf("https://cdn.example.com/live/index.m3u8"), page.streamUrls)
    }

    @Test
    fun readsTitleFromOpenGraphFirst() {
        assertEquals("Great \"Video\"", page.title)
    }

    @Test
    fun fallsBackToTitleTag() {
        val p = HtmlMedia.parse("<title>  Plain\n Title </title>", "https://example.com/")
        assertEquals("Plain Title", p.title)
    }

    @Test
    fun ignoresNonWebSchemes() {
        val p = HtmlMedia.parse("""<video src="data:video/mp4;base64,AAAA"></video><a href="javascript:x.mp4">x</a>""", "https://example.com/")
        assertTrue(p.urls.isEmpty())
    }

    @Test
    fun unescapesEntities() {
        assertEquals("a & b < c ' d", HtmlMedia.unescape("a &amp; b &lt; c &#39; d"))
        assertEquals("&lt;", HtmlMedia.unescape("&amp;lt;"))
        assertEquals("A", HtmlMedia.unescape("&#65;"))
        assertEquals("A", HtmlMedia.unescape("&#x41;"))
    }
}
