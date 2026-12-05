package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistSiblingsTest {
    private fun hidden(vararg urls: String) = PlaylistSiblings.hiddenUrls(urls.toList())

    @Test
    fun theLevelNextToAMasterIsHidden() {
        val master = "https://cdn.example.com/v/master.m3u8?token=1"
        val level = "https://cdn.example.com/v/index-v1-a1.m3u8?token=1"
        assertEquals(setOf(level), hidden(master, level))
    }

    @Test
    fun playlistNamedPlaylistCountsAsAMaster() {
        val master = "https://cdn.example.com/v/playlist.m3u8"
        val a = "https://cdn.example.com/v/video_v1.m3u8"
        val b = "https://cdn.example.com/v/audio-a1.m3u8"
        assertEquals(setOf(a, b), hidden(a, master, b))
    }

    @Test
    fun theOnlyPlaylistNotNamedLikeALevelIsTheMaster() {
        val master = "https://cdn.example.com/v/stream.m3u8"
        val level = "https://cdn.example.com/v/index-1.m3u8"
        assertEquals(setOf(level), hidden(master, level))
    }

    @Test
    fun playlistsInDifferentFoldersAreLeftAlone() {
        assertEquals(emptySet<String>(), hidden("https://a.example.com/one/master.m3u8", "https://a.example.com/two/index-v1.m3u8"))
    }

    @Test
    fun twoUnrelatedPlaylistsAreBothKept() {
        assertEquals(emptySet<String>(), hidden("https://a.example.com/x/episode1.m3u8", "https://a.example.com/x/episode2.m3u8"))
    }

    @Test
    fun aSinglePlaylistIsKept() {
        assertEquals(emptySet<String>(), hidden("https://a.example.com/x/master.m3u8"))
    }
}

class ImageSizesTest {
    @Test
    fun sizeSuffixesAfterAtAreIgnored() {
        assertEquals(
            ImageSizes.sameImageKey("https://img.example.com/p/cat.jpg@200w_200h.webp"),
            ImageSizes.sameImageKey("https://img.example.com/p/cat.jpg@800w.webp?x=1"),
        )
    }

    @Test
    fun sizeSuffixesAfterDotUnderscoreVAreIgnored() {
        assertEquals(
            ImageSizes.sameImageKey("https://m.example.com/I/71abc._V1_SX300_.jpg"),
            ImageSizes.sameImageKey("https://m.example.com/I/71abc._V1_SX1200_.jpg"),
        )
    }

    @Test
    fun differentPicturesKeepDifferentKeys() {
        val a = ImageSizes.sameImageKey("https://img.example.com/p/cat.jpg@200w")
        val b = ImageSizes.sameImageKey("https://img.example.com/p/dog.jpg@200w")
        org.junit.Assert.assertNotEquals(a, b)
    }
}

/** The header-building half of [RequestHeaders]: origin + Referer/Origin/UA map. (Named distinctly: the standalone RequestHeadersTest covers the preview-header policy.) */
class RequestHeadersBuildTest {
    @Test
    fun originIsSchemeAndHost() {
        assertEquals("https://video.example.com", RequestHeaders.originOf("https://video.example.com/watch/1?x=2#t"))
        assertEquals("http://host:8080", RequestHeaders.originOf("HTTP://host:8080/a"))
        assertEquals("https://host", RequestHeaders.originOf("https://user:pw@host/a"))
        assertNull(RequestHeaders.originOf("about:blank"))
        assertNull(RequestHeaders.originOf(null))
    }

    @Test
    fun buildsRefererOriginAndUserAgent() {
        val h = RequestHeaders.build("https://video.example.com/watch/1#t", "Mozilla/5.0 Test")
        assertEquals("https://video.example.com/watch/1", h["Referer"])
        assertEquals("https://video.example.com", h["Origin"])
        assertEquals("Mozilla/5.0 Test", h["User-Agent"])
        assertNull("cookies are added per address by the HTTP client", h["Cookie"])
    }

    @Test
    fun withoutAWebPageOnlyTheUserAgentIsSent() {
        assertEquals(mapOf("User-Agent" to "UA"), RequestHeaders.build("about:blank", "UA"))
        assertEquals(emptyMap<String, String>(), RequestHeaders.build(null, null))
    }
}

class FailReasonTest {
    @Test
    fun classifiesFailures() {
        assertEquals(FailReason(FailReason.Kind.HTTP, 403), FailReason.of(HttpFailure(403)))
        assertEquals(FailReason.Kind.NETWORK, FailReason.of(java.net.UnknownHostException("x")).kind)
        assertEquals(FailReason.Kind.OTHER, FailReason.of(IllegalStateException()).kind)
    }
}
