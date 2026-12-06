package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MergePlanTest {

    @Test
    fun h264PlusAacGoesInMp4AndMuxerCanDoIt() {
        val plan = planMerge(
            TrackFile("My Video.f137.mp4", 60_000, videoCodec = "avc1.640028"),
            TrackFile("My Video.f140.m4a", 59_500, audioCodec = "mp4a.40.2"),
        )
        assertEquals("mp4", plan.container)
        assertEquals("My Video.f137.mp4", plan.outputName)
        assertTrue(plan.muxerCanMerge)
        assertFalse(plan.needsExternalMuxer)
        assertEquals(500L, plan.durationMismatchMs)
    }

    @Test
    fun codecsInferredFromExtensions() {
        val plan = planMerge(TrackFile("movie.mp4", 10_000), TrackFile("sound.m4a", 10_000))
        assertEquals("mp4", plan.container)
        assertTrue(plan.muxerCanMerge)
        assertEquals("movie.mp4", plan.outputName)
    }

    @Test
    fun webmNeedsSdk29ForMediaMuxer() {
        // CHANGED (YouTube quality-list port): VP9+Opus in WebM is now
        // MediaMuxer-mergeable on SDK 29+, where WebM output is
        // supported; below that it still needs an external muxer. The
        // container and output name are unchanged.
        val below = planMerge(
            TrackFile("v.webm", 30_000, videoCodec = "vp09.00.10.08"),
            TrackFile("a.webm", 30_000, audioCodec = "opus"),
            sdkInt = 28,
        )
        assertEquals("webm", below.container)
        assertFalse(below.muxerCanMerge)
        assertTrue(below.needsExternalMuxer)
        assertEquals("v.webm", below.outputName)

        val at29 = planMerge(
            TrackFile("v.webm", 30_000, videoCodec = "vp09.00.10.08"),
            TrackFile("a.webm", 30_000, audioCodec = "opus"),
            sdkInt = 29,
        )
        assertEquals("webm", at29.container)
        assertTrue(at29.muxerCanMerge)
        assertFalse(at29.needsExternalMuxer)
    }

    @Test
    fun mergeSupportedMatrixIsSdkGated() {
        assertTrue(mergeSupported("avc1", "mp4a", sdkInt = 24))
        assertTrue(mergeSupported("avc1", "mp4a", sdkInt = 35))
        assertFalse(mergeSupported("vp09", "opus", sdkInt = 28))
        assertTrue(mergeSupported("vp09", "opus", sdkInt = 29))
        assertFalse(mergeSupported("av01", "mp4a", sdkInt = 33))
        assertTrue(mergeSupported("av01", "mp4a", sdkInt = 34))
        // Cross-family and unsupported pairs are never supported.
        assertFalse(mergeSupported("avc1", "opus", sdkInt = 35))
        assertFalse(mergeSupported("vp09", "mp4a", sdkInt = 35))
        assertFalse(mergeSupported("av01", "opus", sdkInt = 35))
        assertFalse(mergeSupported("hvc1", "mp4a", sdkInt = 35))
        assertFalse(mergeSupported(null, "mp4a", sdkInt = 35))
        assertFalse(mergeSupported("avc1", null, sdkInt = 35))
    }

    @Test
    fun mergeContainerForOnlySupportedPairs() {
        assertEquals("mp4", mergeContainerFor("avc1", "mp4a"))
        assertEquals("webm", mergeContainerFor("vp09", "opus"))
        assertEquals("mp4", mergeContainerFor("av01", "mp4a"))
        assertEquals(null, mergeContainerFor("avc1", "opus"))
        assertEquals(null, mergeContainerFor("vp09", "mp4a"))
        assertEquals(null, mergeContainerFor("hvc1", "mp4a"))
        assertEquals(null, mergeContainerFor(null, "mp4a"))
    }

    @Test
    fun av1PlusAacGoesInMp4OnlyFromSdk34() {
        val below = planMerge(
            TrackFile("v.mp4", 30_000, videoCodec = "av01.0.08M.08"),
            TrackFile("a.m4a", 30_000, audioCodec = "mp4a.40.2"),
            sdkInt = 33,
        )
        assertEquals("mp4", below.container)
        assertFalse(below.muxerCanMerge)
        val at34 = planMerge(
            TrackFile("v.mp4", 30_000, videoCodec = "av01.0.08M.08"),
            TrackFile("a.m4a", 30_000, audioCodec = "mp4a.40.2"),
            sdkInt = 34,
        )
        assertTrue(at34.muxerCanMerge)
        assertFalse(at34.needsExternalMuxer)
    }

    @Test
    fun isSupportedOnMatchesThePlanContainer() {
        val plan = planMerge(
            TrackFile("v.webm", 30_000, videoCodec = "vp09.00.10.08"),
            TrackFile("a.webm", 30_000, audioCodec = "opus"),
            sdkInt = 29,
        )
        assertTrue(plan.isSupportedOn(29))
        assertFalse(plan.isSupportedOn(28))
    }

    @Test
    fun opusWithMp4VideoFallsBackToMkv() {
        val plan = planMerge(
            TrackFile("v.mp4", 30_000, videoCodec = "avc1.640028"),
            TrackFile("a.opus", 30_000, audioCodec = "opus"),
        )
        assertEquals("mkv", plan.container)
        assertTrue(plan.needsExternalMuxer)
        assertEquals("v.mkv", plan.outputName)
    }

    @Test
    fun h265AndUnknownCodecsGoToMkv() {
        val h265 = planMerge(
            TrackFile("v.mp4", 30_000, videoCodec = "hvc1.1.6.L120"),
            TrackFile("a.m4a", 30_000, audioCodec = "mp4a.40.2"),
        )
        assertEquals("mkv", h265.container)
        assertFalse(h265.muxerCanMerge)

        val unknown = planMerge(TrackFile("v.mkv", 30_000), TrackFile("a.m4a", 30_000))
        assertEquals("mkv", unknown.container)
        assertTrue(unknown.needsExternalMuxer)
    }

    @Test
    fun mp3AudioIsMp4ButNotMuxerSafe() {
        // MediaMuxer writes no mp3 audio track in our supported set: mp4 container, external muxer.
        val plan = planMerge(
            TrackFile("v.mp4", 30_000, videoCodec = "avc1.640028"),
            TrackFile("a.mp3", 30_000, audioCodec = "mp3"),
        )
        assertEquals("mp4", plan.container)
        assertFalse(plan.muxerCanMerge)
        assertTrue(plan.needsExternalMuxer)
    }
}
