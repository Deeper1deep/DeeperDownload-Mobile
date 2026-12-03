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
    fun webmStaysWebmAndNeedsAnExternalMuxer() {
        val plan = planMerge(
            TrackFile("v.webm", 30_000, videoCodec = "vp09.00.10.08"),
            TrackFile("a.webm", 30_000, audioCodec = "opus"),
        )
        assertEquals("webm", plan.container)
        assertFalse(plan.muxerCanMerge)
        assertTrue(plan.needsExternalMuxer)
        assertEquals("v.webm", plan.outputName)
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
