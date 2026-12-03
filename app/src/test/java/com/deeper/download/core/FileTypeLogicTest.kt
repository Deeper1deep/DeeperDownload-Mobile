package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FileTypeLogicTest {
    @Test
    fun extensionBasics() {
        assertEquals("mp4", extensionOf("movie.mp4"))
        assertEquals("mp4", extensionOf("MOVIE.MP4"))
        assertEquals("gz", extensionOf("archive.tar.gz"))
        assertEquals("pdf", extensionOf("my report.PDF"))
    }

    @Test
    fun extensionHandlesQueryStringsAndPaths() {
        assertEquals("mp4", extensionOf("a.mp4?x=1"))
        assertEquals("mp4", extensionOf("a.mp4?token=abc&dl=1"))
        assertEquals("zip", extensionOf("a.zip#frag"))
        assertEquals("mp3", extensionOf("https://example.com/song.mp3?dl=1"))
        assertEquals("mp4", extensionOf("some/folder/movie.mp4"))
    }

    @Test
    fun extensionMissingCases() {
        assertEquals("", extensionOf("noextension"))
        assertEquals("", extensionOf("file."))
        assertEquals("", extensionOf(".gitignore"))
        assertEquals("", extensionOf(""))
        assertEquals("", extensionOf("folder.with.dots/file"))
    }

    @Test
    fun categories() {
        assertEquals("video", fileCategory("movie.mkv"))
        assertEquals("video", fileCategory("clip.WEBM"))
        assertEquals("audio", fileCategory("song.flac"))
        assertEquals("audio", fileCategory("voice.opus"))
        assertEquals("image", fileCategory("photo.JPG"))
        assertEquals("image", fileCategory("icon.svg"))
        assertEquals("archive", fileCategory("backup.7z"))
        assertEquals("archive", fileCategory("disk.iso"))
        assertEquals("document", fileCategory("paper.pdf"))
        assertEquals("document", fileCategory("sheet.xlsx"))
        assertEquals("apk", fileCategory("app.apk"))
        assertEquals("apk", fileCategory("app.xapk"))
    }

    @Test
    fun categoryEdgeCases() {
        assertEquals("video", fileCategory("a.mp4?x=1"))
        assertEquals("other", fileCategory("noextension"))
        assertEquals("other", fileCategory("data.bin"))
        assertEquals("other", fileCategory("file."))
        assertEquals("other", fileCategory(""))
        // This helper's contract has no torrent category.
        assertEquals("other", fileCategory("linux.torrent"))
    }
}
