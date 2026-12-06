package com.deeper.download.browser

import com.deeper.download.core.YoutubeUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The browser capture half of the YouTube fix: the entry must be
 * recognised on first load (every YouTube watch form, mobile included),
 * survive same-video navigation, and never be dropped by the picker —
 * with its label following the real page title, not the bare host.
 */
class YouTubeCaptureFixTest {

    private fun youTubeEntry(url: String, label: String = "m.youtube.com") =
        DetectedMedia(url, MediaKind.VIDEO, label, source = MediaSource.PLAYER)

    @Test
    fun mobileAndDesktopWatchFormsAreVideoUrls() {
        val videoId = "dQw4w9WgXcQ"
        val forms = listOf(
            "https://m.youtube.com/watch?v=$videoId",
            "https://www.youtube.com/watch?v=$videoId",
            "https://youtube.com/watch?v=$videoId",
            "https://m.youtube.com/watch?v=$videoId&si=abc&pp=xyz",
            "https://www.youtube.com/watch?v=$videoId&list=PL1234567890123456&index=3",
            "https://www.youtube.com/shorts/$videoId",
            "https://youtu.be/$videoId",
            "https://www.youtube.com/embed/$videoId",
            "https://www.youtube.com/live/$videoId",
            "https://m.youtube.com/watch?v=$videoId#t=10",
        )
        for (form in forms) {
            assertTrue("expected a video URL: $form", YoutubeUrls.isYouTubeVideoUrl(form))
            assertEquals(videoId, YoutubeUrls.videoId(form))
        }
        // Pages that name no single video are not video URLs.
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://m.youtube.com/"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/@IShowSpeed"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/results?search_query=cats"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://www.youtube.com/playlist?list=PL1234567890123456"))
        assertFalse(YoutubeUrls.isYouTubeVideoUrl("https://example.com/watch?v=$videoId"))
    }

    @Test
    fun sameVideoUnderDifferentQueriesIsTheSameDocument() {
        val key = pageDocumentKey("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(key, pageDocumentKey("https://m.youtube.com/watch?v=dQw4w9WgXcQ&si=abc"))
        assertEquals(key, pageDocumentKey("https://www.youtube.com/watch?v=dQw4w9WgXcQ&pp=xyz"))
        assertEquals(key, pageDocumentKey("https://m.youtube.com/watch?v=dQw4w9WgXcQ#t=30"))
        // A different video is a different document, so stale results are replaced.
        assertTrue(key != pageDocumentKey("https://m.youtube.com/watch?v=otherVideo1"))
        // Non-YouTube pages keep the old rule: a query change is a new document.
        assertTrue(
            pageDocumentKey("https://example.com/page?a=1") != pageDocumentKey("https://example.com/page?a=2"),
        )
    }

    @Test
    fun collectorLabelFollowsTheRealTitleOverTheBareHost() {
        val collector = MediaCollector()
        val url = "https://m.youtube.com/watch?v=dQw4w9WgXcQ"
        // First offer: the title has not arrived yet, so the label is the host.
        assertTrue(collector.addDetected(youTubeEntry(url, "m.youtube.com")))
        assertEquals("m.youtube.com", collector.listed.single().label)
        // Second offer with the real title (the title callback re-offers):
        // the label refreshes, and the entry is still listed once.
        assertTrue(collector.addDetected(youTubeEntry(url, "HUGE ANNOUNCEMENT.")))
        assertEquals(1, collector.listed.size)
        assertEquals("HUGE ANNOUNCEMENT.", collector.listed.single().label)
        // A later host-labelled offer never overwrites the real title.
        collector.addDetected(youTubeEntry(url, "m.youtube.com"))
        assertEquals("HUGE ANNOUNCEMENT.", collector.listed.single().label)
    }

    @Test
    fun youTubeEntryIsNeverDroppedForACapturedStream() {
        val youTube = youTubeEntry("https://m.youtube.com/watch?v=dQw4w9WgXcQ", "HUGE ANNOUNCEMENT.")
        val captured = DetectedMedia(
            "https://cdn.example.com/main/master.m3u8",
            MediaKind.STREAM,
            "master",
            source = MediaSource.REQUEST,
            height = 1080,
        )
        val picked = MediaPicker.pick(listOf(captured, youTube))
        assertEquals(listOf(youTube.url), picked.map { it.url })
        // Even when the captured stream arrived first and is taller.
        val pickedReversed = MediaPicker.pick(listOf(youTube, captured))
        assertEquals(listOf(youTube.url), pickedReversed.map { it.url })
    }

    @Test
    fun thumbnailsAreSupplementaryOnlyOnceTheVideoEntryExists() {
        val collector = MediaCollector()
        // Before the video entry exists, thumbnails are all the sheet has
        // (the Bug A symptom: Image (5), Video (0)).
        collector.addPage(
            listOf(PageMedia("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "img", 480, 360)),
            null,
        )
        assertEquals(1, collector.listed.size)
        assertEquals(MediaKind.IMAGE, collector.listed.single().kind)
        // Once the YouTube entry exists, it is what the sheet lists and
        // the thumbnail is supplementary only — never a substitute.
        collector.addDetected(youTubeEntry("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(2, collector.items.size)
        assertEquals(listOf("https://m.youtube.com/watch?v=dQw4w9WgXcQ"), collector.listed.map { it.url })
    }

    @Test
    fun pickerKeepsRequestAudioNextToTheYouTubeVideo() {
        val picked = MediaPicker.pick(
            listOf(
                youTubeEntry("https://m.youtube.com/watch?v=dQw4w9WgXcQ", "HUGE ANNOUNCEMENT."),
                DetectedMedia("https://cdn.example.com/episode.mp3", MediaKind.AUDIO, "ep", source = MediaSource.REQUEST),
            ),
        )
        assertEquals(
            listOf("https://m.youtube.com/watch?v=dQw4w9WgXcQ", "https://cdn.example.com/episode.mp3"),
            picked.map { it.url },
        )
    }
}
