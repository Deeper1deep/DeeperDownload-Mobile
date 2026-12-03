package com.deeper.download.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaClassifierTest {
    @Test
    fun recognisesMediaByExtension() {
        assertEquals(MediaKind.VIDEO, MediaClassifier.fromRequest("https://cdn.example.com/a/clip.mp4"))
        assertEquals(MediaKind.VIDEO, MediaClassifier.fromRequest("https://cdn.example.com/clip.MKV?token=abc"))
        assertEquals(MediaKind.AUDIO, MediaClassifier.fromRequest("https://cdn.example.com/song.m4a"))
        assertEquals(MediaKind.STREAM, MediaClassifier.fromRequest("https://cdn.example.com/live/master.m3u8?x=1"))
        assertEquals(MediaKind.FILE, MediaClassifier.fromRequest("https://example.com/files/book.pdf"))
    }

    @Test
    fun ignoresThingsThatAreNotMedia() {
        assertNull(MediaClassifier.fromRequest("https://example.com/app.js"))
        assertNull(MediaClassifier.fromRequest("https://example.com/watch?v=12"))
        assertNull(MediaClassifier.fromRequest("https://example.com/logo.png"))
        assertNull(MediaClassifier.fromRequest("blob:https://example.com/1234"))
        assertNull(MediaClassifier.fromRequest("data:video/mp4;base64,AAAA"))
    }

    @Test
    fun streamPiecesAreNeverOffered() {
        assertNull(MediaClassifier.fromRequest("https://cdn.example.com/v/seg-12.ts"))
        assertNull(MediaClassifier.fromRequest("https://cdn.example.com/v/chunk_0003.m4s"))
        assertNull(MediaClassifier.fromRequest("https://cdn.example.com/v/segment12.aac"))
        assertNull(MediaClassifier.fromRequest("https://cdn.example.com/v/manifest.mpd"))
        assertTrue(MediaClassifier.isSegment("https://cdn.example.com/v/frag-9.mp4"))
        // A normal file that merely has a number in its name is still a file.
        assertEquals(MediaKind.VIDEO, MediaClassifier.fromRequest("https://cdn.example.com/episode-12.mp4"))
    }

    @Test
    fun readsTheTypeFromTheAddress() {
        assertEquals(MediaKind.VIDEO, MediaClassifier.fromRequest("https://r1.googlevideo.example/videoplayback?id=1&mime=video%2Fmp4&itag=18"))
        assertEquals(MediaKind.AUDIO, MediaClassifier.fromRequest("https://r1.googlevideo.example/videoplayback?mime=audio%2Fwebm"))
        assertNull(MediaClassifier.fromRequest("https://example.com/x?mime=text%2Fhtml"))
    }

    @Test
    fun mimeTypes() {
        assertEquals(MediaKind.VIDEO, MediaClassifier.fromMime("video/mp4"))
        assertEquals(MediaKind.AUDIO, MediaClassifier.fromMime("Audio/MPEG; charset=x"))
        assertEquals(MediaKind.STREAM, MediaClassifier.fromMime("application/vnd.apple.mpegurl"))
        assertNull(MediaClassifier.fromMime("text/html"))
    }
}

class MediaCollectorTest {
    @Test
    fun collectsRequestsAndSkipsDuplicates() {
        val c = MediaCollector()
        assertTrue(c.addRequest("https://cdn.example.com/a.mp4?token=1"))
        assertFalse("same file, another token", c.addRequest("https://cdn.example.com/a.mp4?token=2"))
        assertTrue(c.addRequest("https://cdn.example.com/b.mp3"))
        assertFalse(c.addRequest("https://cdn.example.com/app.js"))
        assertEquals(listOf("a.mp4", "b.mp3"), c.items.map { it.label })
    }

    @Test
    fun capsTheListSize() {
        val c = MediaCollector(max = 3)
        for (i in 1..10) c.addRequest("https://cdn.example.com/$i.mp4")
        assertEquals(3, c.items.size)
    }

    @Test
    fun pageVideosAndAudioAreKeptEvenWithoutAnExtension() {
        val c = MediaCollector()
        val changed = c.addPage(
            listOf(
                PageMedia("https://cdn.example.com/stream/abc", "video", 1280, 720),
                PageMedia("https://cdn.example.com/stream/def", "audio", 0, 0),
            ),
            "Title",
        )
        assertTrue(changed)
        assertEquals(listOf(MediaKind.VIDEO, MediaKind.AUDIO), c.items.map { it.kind })
        assertEquals(720, c.items[0].height)
    }

    @Test
    fun smallImagesAreIgnored() {
        val c = MediaCollector()
        c.addPage(
            listOf(
                PageMedia("https://example.com/icon.png", "img", 32, 32),
                PageMedia("https://example.com/pixel.gif", "img", 1, 1),
                PageMedia("https://example.com/photo.jpg", "img", 1600, 900),
                PageMedia("https://example.com/banner.jpg", "img", 1600, 120),
            ),
            null,
        )
        assertEquals(listOf("photo.jpg"), c.items.map { it.label })
        assertEquals(MediaKind.IMAGE, c.items.single().kind)
    }

    @Test
    fun linksToFilesAreListedButPlainLinksAreNot() {
        val c = MediaCollector()
        c.addPage(
            listOf(
                PageMedia("https://example.com/about", "link", 0, 0),
                PageMedia("https://example.com/files/manual.pdf", "link", 0, 0),
                PageMedia("https://example.com/v/film.mp4", "link", 0, 0),
            ),
            null,
        )
        assertEquals(listOf("manual.pdf", "film.mp4"), c.items.map { it.label })
    }

    @Test
    fun metaVideoThatIsAnEmbedPageIsIgnored() {
        val c = MediaCollector()
        c.addPage(
            listOf(
                PageMedia("https://example.com/embed/12345", "meta", 0, 0),
                PageMedia("https://example.com/video/12345.mp4", "meta", 0, 0),
                PageMedia("https://example.com/cover", "cover", 0, 0),
            ),
            "My page",
        )
        assertEquals(listOf(MediaKind.VIDEO, MediaKind.IMAGE), c.items.map { it.kind })
    }

    @Test
    fun segmentsFromThePageAreIgnored() {
        val c = MediaCollector()
        c.addPage(listOf(PageMedia("https://cdn.example.com/seg-1.ts", "video", 0, 0)), null)
        assertTrue(c.items.isEmpty())
    }

    @Test
    fun aLaterEntryWithASizeReplacesOneWithout() {
        val c = MediaCollector()
        c.addRequest("https://cdn.example.com/a.mp4")
        assertTrue(c.addPage(listOf(PageMedia("https://cdn.example.com/a.mp4", "video", 1920, 1080)), null))
        assertEquals(1, c.items.size)
        assertEquals(1080, c.items.single().height)
        assertEquals("a.mp4", c.items.single().label)
    }

    @Test
    fun hidingQualityPlaylistsOfAListedStream() {
        val c = MediaCollector()
        c.addRequest("https://cdn.example.com/master.m3u8")
        c.addRequest("https://cdn.example.com/720/index.m3u8")
        c.hide(listOf("https://cdn.example.com/720/index.m3u8"))
        assertEquals(listOf("https://cdn.example.com/master.m3u8"), c.items.map { it.url })
    }

    @Test
    fun clearEmptiesEverything() {
        val c = MediaCollector()
        c.addRequest("https://cdn.example.com/a.mp4")
        c.hide(listOf("https://cdn.example.com/a.mp4"))
        c.clear()
        c.addRequest("https://cdn.example.com/a.mp4")
        assertEquals(1, c.items.size)
    }
}

class PageScanTest {
    @Test
    fun readsTheScriptResult() {
        val raw = "\"[{\\\"u\\\":\\\"https://a.com/x.mp4\\\",\\\"s\\\":\\\"video\\\",\\\"w\\\":640,\\\"h\\\":360}]\""
        val list = PageScan.parse(raw)
        assertEquals(1, list.size)
        assertEquals(PageMedia("https://a.com/x.mp4", "video", 640, 360), list[0])
    }

    @Test
    fun badInputGivesEmptyList() {
        assertTrue(PageScan.parse(null).isEmpty())
        assertTrue(PageScan.parse("null").isEmpty())
        assertTrue(PageScan.parse("\"not json\"").isEmpty())
        assertTrue(PageScan.parse("").isEmpty())
    }
}

class MediaPickerTest {
    private fun stream(url: String, source: MediaSource = MediaSource.REQUEST) = DetectedMedia(url, MediaKind.STREAM, "s", source = source)
    private fun video(url: String, h: Int = 0, source: MediaSource = MediaSource.REQUEST) = DetectedMedia(url, MediaKind.VIDEO, "v", height = h, source = source)
    private fun image(url: String, w: Int, h: Int) = DetectedMedia(url, MediaKind.IMAGE, "i", w, h, MediaSource.PLAYER)

    @Test
    fun theMasterPlaylistNextToItsLevelsIsListedOnce() {
        val c = MediaCollector()
        c.addRequest("https://cdn.example.com/v/master.m3u8?t=1")
        c.addRequest("https://cdn.example.com/v/index-v1-a1.m3u8?t=1")
        assertEquals(listOf("https://cdn.example.com/v/master.m3u8?t=1"), c.items.map { it.url })
    }

    @Test
    fun onlyTheMainVideoIsListedAndPlayerStreamsWin() {
        val picked = MediaPicker.pick(
            listOf(
                video("https://cdn.example.com/ad.mp4", 360),
                stream("https://cdn.example.com/main/master.m3u8", MediaSource.PLAYER),
                video("https://cdn.example.com/other.mp4", 1080),
            ),
        )
        assertEquals(listOf("https://cdn.example.com/main/master.m3u8"), picked.map { it.url })
    }

    @Test
    fun withoutAStreamThePlayersVideoThenTheBiggestWins() {
        val picked = MediaPicker.pick(listOf(video("https://x.com/a.mp4", 1080), video("https://x.com/b.mp4", 480, MediaSource.PLAYER)))
        assertEquals(listOf("https://x.com/b.mp4"), picked.map { it.url })
        val biggest = MediaPicker.pick(listOf(video("https://x.com/a.mp4", 480), video("https://x.com/b.mp4", 1080)))
        assertEquals(listOf("https://x.com/b.mp4"), biggest.map { it.url })
    }

    @Test
    fun picturesAreDroppedWhenAnythingElseWasFound() {
        val picked = MediaPicker.pick(listOf(image("https://x.com/p.jpg", 800, 600), video("https://x.com/a.mp4", 480)))
        assertEquals(listOf(MediaKind.VIDEO), picked.map { it.kind })
    }

    @Test
    fun picturesAloneAreKeptOncePerPictureAtTheirBiggestSize() {
        val picked = MediaPicker.pick(
            listOf(
                image("https://img.x.com/cat.jpg@200w", 200, 200),
                image("https://img.x.com/cat.jpg@800w", 800, 800),
                image("https://img.x.com/dog.jpg@300w", 300, 300),
            ),
        )
        assertEquals(listOf("https://img.x.com/cat.jpg@800w", "https://img.x.com/dog.jpg@300w"), picked.map { it.url })
    }

    @Test
    fun deliberateLinksStayNextToTheMainVideo() {
        val c = MediaCollector()
        c.addPage(
            listOf(
                PageMedia("https://x.com/clip.mp4", "video", 1280, 720),
                PageMedia("https://x.com/files/manual.pdf", "link", 0, 0),
                PageMedia("https://x.com/hls/master.m3u8", "link", 0, 0),
            ),
            null,
        )
        assertEquals(listOf("clip.mp4", "manual.pdf", "master.m3u8"), c.listed.map { it.label })
    }
}
