package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpInfoTest {

    private val singleVideo = """
        {
          "id": "abc123XYZ",
          "title": "A Test Video",
          "uploader": "Test Channel",
          "duration": 754,
          "thumbnail": "https://i.example.com/maxres.jpg",
          "webpage_url": "https://video.example.com/watch?v=abc123XYZ",
          "_type": "video",
          "formats": [
            {"format_id": "137", "ext": "mp4", "height": 1080, "width": 1920, "fps": 30,
             "vcodec": "avc1.640028", "acodec": "none", "filesize": null, "filesize_approx": 52428800,
             "tbr": 2500.5, "protocol": "https", "format_note": "1080p"},
            {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2",
             "filesize": 12582912, "tbr": 128.0, "protocol": "https", "format_note": "medium"},
            {"format_id": "18", "ext": "mp4", "height": 360, "width": 640,
             "vcodec": "avc1.42001E", "acodec": "mp4a.40.2", "filesize": 20971520,
             "tbr": 512.0, "protocol": "https", "format_note": "360p"}
          ],
          "subtitles": {"en": [{"ext": "vtt", "url": "https://x/en.vtt"}, {"ext": "json3", "url": "https://x/en.json3"}]},
          "automatic_captions": {"ar": [{"ext": "vtt", "url": "https://x/ar.vtt"}], "en": [{"ext": "srv3", "url": "https://x/en.srv3"}]}
        }
    """.trimIndent()

    @Test
    fun formatHeadersAreKept() {
        val json = """{"id":"1","formats":[{"format_id":"h","ext":"mp4","vcodec":"avc1","acodec":"mp4a",
            "url":"https://v.example.com/a.mp4","protocol":"https",
            "http_headers":{"Referer":"https://www.example.com/","Cookie":"a=b","N":1}}]}"""
        val f = parseYtDlpJson(json)!!.formats.single()
        assertEquals(mapOf("Referer" to "https://www.example.com/", "Cookie" to "a=b"), f.headers)
    }

    @Test
    fun singleVideoFieldsAndFormats() {
        val info = parseYtDlpJson(singleVideo)!!
        assertFalse(info.isPlaylist)
        assertEquals("abc123XYZ", info.id)
        assertEquals("A Test Video", info.title)
        assertEquals("Test Channel", info.uploader)
        assertEquals(754, info.durationSec)
        assertEquals("https://i.example.com/maxres.jpg", info.thumbnail)
        assertEquals(3, info.formats.size)

        val hd = info.formats[0]
        assertEquals("137", hd.formatId)
        assertEquals(1080, hd.height)
        assertEquals(52428800L, hd.fileSize) // fell back to filesize_approx
        assertFalse(hd.exactSize)
        assertTrue(hd.hasVideo)
        assertFalse(hd.hasAudio)

        val audio = info.formats[1]
        assertTrue(audio.hasAudio)
        assertFalse(audio.hasVideo)
        assertEquals(12582912L, audio.fileSize)
        assertTrue(audio.exactSize)

        // Subtitles and auto-captions merged by language.
        assertEquals(listOf("en", "ar"), info.subtitles.map { it.language })
        assertEquals(listOf("vtt", "json3", "srv3"), info.subtitles[0].exts)
        assertEquals(listOf("vtt"), info.subtitles[1].exts)
    }

    @Test
    fun playlistEntries() {
        val json = """
            {"_type": "playlist", "id": "PLxyz", "title": "My Playlist",
             "entries": [
               {"id": "v1", "title": "First", "webpage_url": "https://video.example.com/watch?v=v1"},
               {"id": "v2", "title": "Second", "url": "https://video.example.com/watch?v=v2"},
               {"url": "https://video.example.com/watch?v=v3"}
             ]}
        """.trimIndent()
        val info = parseYtDlpJson(json)!!
        assertTrue(info.isPlaylist)
        assertEquals("My Playlist", info.playlistTitle)
        assertEquals(3, info.entries.size)
        assertEquals(YtPlaylistEntry(1, "v1", "First", "https://video.example.com/watch?v=v1"), info.entries[0])
        assertEquals(2, info.entries[1].index)
        assertEquals("https://video.example.com/watch?v=v2", info.entries[1].url)
        assertNull(info.entries[2].id)
        assertEquals("https://video.example.com/watch?v=v3", info.entries[2].url)
    }

    @Test
    fun hundredEntryPlaylist() {
        val entries = (1..100).joinToString(",") { i ->
            """{"id": "v$i", "title": "Video $i", "webpage_url": "https://video.example.com/watch?v=v$i"}"""
        }
        val info = parseYtDlpJson("""{"_type": "playlist", "title": "Big", "entries": [$entries]}""")!!
        assertEquals(100, info.entries.size)
        assertEquals(1, info.entries.first().index)
        assertEquals(100, info.entries.last().index)
        assertEquals("Video 100", info.entries.last().title)
    }

    @Test
    fun missingFieldsAndThumbnailFallback() {
        val bare = parseYtDlpJson("{}")!!
        assertNull(bare.id)
        assertNull(bare.title)
        assertTrue(bare.formats.isEmpty())
        assertFalse(bare.isPlaylist)

        val thumbs = parseYtDlpJson(
            """{"id": "x", "thumbnails": [{"url": "https://i/small.jpg", "height": 90}, {"url": "https://i/big.jpg", "height": 720}]}""",
        )!!
        assertEquals("https://i/big.jpg", thumbs.thumbnail)
    }

    @Test
    fun notAnObjectReturnsNull() {
        assertNull(parseYtDlpJson("not json at all"))
        assertNull(parseYtDlpJson("[1,2,3]"))
        assertNull(parseYtDlpJson(""))
    }
}
