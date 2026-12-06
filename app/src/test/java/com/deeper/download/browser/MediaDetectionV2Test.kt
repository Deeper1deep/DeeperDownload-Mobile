package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaDetectionV2Test {
    @Test fun dashAndHlsMimeAreStreams() {
        assertEquals(MediaKind.STREAM, MediaClassifier.fromMime("application/dash+xml"))
        assertEquals(MediaKind.STREAM, MediaClassifier.fromMime("Application/X-MpegURL; charset=utf-8"))
        assertEquals(MediaKind.STREAM, MediaClassifier.fromMime("audio/mpegurl"))
    }

    @Test fun formatNames() {
        assertEquals("HLS", MediaDisplay.format("https://a.com/x/index.m3u8?t=1", MediaKind.STREAM, null))
        assertEquals("DASH", MediaDisplay.format("https://a.com/manifest", MediaKind.STREAM, "application/dash+xml"))
        assertEquals("MP4", MediaDisplay.format("https://a.com/v.mp4", MediaKind.VIDEO, null))
        assertEquals("", MediaDisplay.format("https://a.com/v", MediaKind.VIDEO, null))
    }

    @Test fun safeUrlDropsQueryAndShortens() {
        val u = MediaDisplay.safeUrl("https://cdn.example.com/a/b.mp4?token=SECRET&sig=1#x")
        assertEquals("cdn.example.com/a/b.mp4", u)
        assertFalse(MediaDisplay.safeUrl("https://h.com/" + "a".repeat(200) + "?token=SECRET").contains("SECRET"))
        assertTrue(MediaDisplay.safeUrl("https://h.com/" + "a".repeat(200), 40).length <= 40)
    }

    @Test fun pageScanParsesMimeAndDuration() {
        val raw = """[{"u":"https://a.com/v.mp4","s":"video","w":1280,"h":720,"t":"video/mp4","d":93}]"""
        val m = PageScan.parse(raw).single()
        assertEquals("video/mp4", m.mime)
        assertEquals(93, m.duration)
        val c = MediaCollector()
        c.addPage(listOf(m), "Title")
        val d = c.items.single()
        assertEquals("video/mp4", d.mime)
        assertEquals(93, d.durationSeconds)
        assertEquals(720, d.height)
    }

    @Test fun networkLogFindsManifestsFetchedByScripts() {
        val c = MediaCollector()
        c.addPage(
            listOf(
                PageMedia("https://a.com/live/master.m3u8", "perf", 0, 0),
                PageMedia("https://a.com/dash/manifest.mpd", "perf", 0, 0),
                PageMedia("https://a.com/app.js", "perf", 0, 0),
                PageMedia("https://a.com/seg-12.ts", "perf", 0, 0),
            ),
            null,
        )
        val items = c.items
        assertEquals(2, items.size)
        assertTrue(items.all { it.kind == MediaKind.STREAM && it.source == MediaSource.PERFORMANCE })
    }

    @Test fun declaredTypeClassifiesMetadataWithoutExtension() {
        val c = MediaCollector()
        c.addPage(listOf(PageMedia("https://a.com/watch/stream?id=9", "meta", 0, 0, "application/x-mpegURL")), null)
        assertEquals(MediaKind.STREAM, c.items.single().kind)
    }

    @Test fun youTubeEmbedBecomesWatchEntry() {
        val c = MediaCollector()
        c.addPage(listOf(PageMedia("https://www.youtube.com/embed/dQw4w9WgXcQ", "frame", 0, 0)), "Page")
        val d = c.items.single()
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", d.url)
        assertNotNull(d)
        // An embed of an unknown player is not offered.
        val c2 = MediaCollector()
        c2.addPage(listOf(PageMedia("https://other.com/embed/xyz", "frame", 0, 0)), null)
        assertTrue(c2.items.isEmpty())
    }

    @Test fun blobPlayerStillNeverBecomesAnEntry() {
        val c = MediaCollector()
        c.addPage(listOf(PageMedia("", "blob", 0, 0)), null)
        assertTrue(c.items.isEmpty())
        assertTrue(c.hasBlobOnlyPlayer)
    }
}
