package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetRoutingTest {

    private val watch = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
    private val googlevideo = "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1&mime=video%2Fmp4"

    @Test
    fun watchUrlGoesToTheExtractor() {
        assertEquals(SheetRoute.YOUTUBE_ENTRY, SheetRouting.route(watch, watch, isStream = false))
        assertEquals(
            SheetRoute.YOUTUBE_ENTRY,
            SheetRouting.route(watch, "https://www.youtube.com/embed/dQw4w9WgXcQ", isStream = false),
        )
    }

    @Test
    fun googlevideoEntryOnAYoutubePageResolvesThePageNotTheAddress() {
        assertEquals(SheetRoute.YOUTUBE_PAGE, SheetRouting.route(watch, googlevideo, isStream = false))
        assertEquals(
            SheetRoute.YOUTUBE_PAGE,
            SheetRouting.route("https://m.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1&index=2", googlevideo, isStream = false),
        )
    }

    @Test
    fun googlevideoEntryOnAnotherPageIsProbedAsAFile() {
        assertEquals(
            SheetRoute.FILE,
            SheetRouting.route("https://video.example.com/page", googlevideo, isStream = false),
        )
        assertEquals(SheetRoute.FILE, SheetRouting.route(null, googlevideo, isStream = false))
    }

    @Test
    fun playlistAddressGoesToTheStreamPath() {
        assertEquals(
            SheetRoute.STREAM,
            SheetRouting.route("https://video.example.com/page", "https://cdn.example.com/master.m3u8", isStream = true),
        )
    }

    @Test
    fun dashManifestRoutesToTheStreamPath() {
        // D11: an .mpd routes to the stream path; the view model then reports it distinctly
        // (DashUnsupported) instead of downloading DASH.
        assertEquals(SheetRoute.STREAM, SheetRouting.route("https://example.com/watch", "https://cdn.example.com/v/manifest.mpd", false))
    }

    @Test
    fun dashManifestDetectionToleratesXmlHeadersAndALeadingComment() {
        assertTrue(SheetRouting.isDashManifest("""<?xml version="1.0"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011"></MPD>"""))
        assertTrue(SheetRouting.isDashManifest("""<!-- generated --><MPD xmlns="urn:mpeg:dash:schema:mpd:2011"></MPD>"""))
        assertTrue(SheetRouting.isDashManifest("  <MPD></MPD>"))
        assertTrue(SheetRouting.isDashManifest("""<MPD>"""))
        assertFalse(SheetRouting.isDashManifest("#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(SheetRouting.isDashManifest("""<html><body>not a manifest</body></html>"""))
        assertFalse(SheetRouting.isDashManifest("""<MPDfoo></MPDfoo>"""))
    }

    @Test
    fun ordinaryFileAddressGoesToTheFilePath() {
        assertEquals(
            SheetRoute.FILE,
            SheetRouting.route("https://video.example.com/page", "https://cdn.example.com/clip.mp4", isStream = false),
        )
    }

    @Test
    fun googlevideoHostDetection() {
        assertTrue(SheetRouting.isGoogleVideoUrl("https://googlevideo.com/videoplayback?x=1"))
        assertTrue(SheetRouting.isGoogleVideoUrl("https://rr2---sn-xyz.googlevideo.com/videoplayback"))
        assertFalse(SheetRouting.isGoogleVideoUrl("https://notgooglevideo.com/videoplayback"))
        assertFalse(SheetRouting.isGoogleVideoUrl("https://googlevideo.com.evil.example/videoplayback"))
        assertFalse(SheetRouting.isGoogleVideoUrl("not a url"))
    }

    @Test
    fun unavailableIsADistinctFailureKind() {
        // The sheet maps YouTubeUnavailableException to this kind so it can
        // show the unavailable message instead of the generic probe failure.
        assertEquals(FailReason.Kind.UNAVAILABLE, FailReason(FailReason.Kind.UNAVAILABLE).kind)
    }
}
