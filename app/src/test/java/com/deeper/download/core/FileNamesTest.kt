package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    @Test
    fun sanitizeRemovesIllegalCharacters() {
        // One sanitization rule for the whole app (P3): illegal
        // characters are removed, as in sanitizeFileName — not replaced.
        assertEquals("abcd.mp4", FileNames.sanitize("a/b:c*d?.mp4"))
    }

    @Test
    fun sanitizeBlocksPathTraversal() {
        val name = FileNames.sanitize("../../etc/passwd")
        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
        assertFalse(name.startsWith("."))
    }

    @Test
    fun sanitizeFallsBackWhenEmpty() {
        assertEquals("download", FileNames.sanitize(""))
        assertEquals("download", FileNames.sanitize("..."))
        assertEquals("download", FileNames.sanitize(null))
    }

    @Test
    fun sanitizeKeepsArabicNames() {
        assertEquals("فيديو جديد.mp4", FileNames.sanitize("فيديو جديد.mp4"))
    }

    @Test
    fun sanitizeShortensLongNamesButKeepsExtension() {
        val name = FileNames.sanitize("x".repeat(300) + ".mp4")
        assertTrue(name.length <= 120)
        assertTrue(name.endsWith(".mp4"))
    }

    @Test
    fun contentDispositionPlainAndQuoted() {
        assertEquals("video one.mp4", FileNames.fromContentDisposition("attachment; filename=\"video one.mp4\""))
        assertEquals("a.zip", FileNames.fromContentDisposition("attachment; filename=a.zip"))
        assertNull(FileNames.fromContentDisposition("inline"))
        assertNull(FileNames.fromContentDisposition(null))
    }

    @Test
    fun contentDispositionExtendedNameWins() {
        val header = "attachment; filename=\"fallback.mp4\"; filename*=UTF-8''%D9%81%D9%8A%D8%AF%D9%8A%D9%88.mp4"
        assertEquals("فيديو.mp4", FileNames.fromContentDisposition(header))
    }

    @Test
    fun nameFromUrl() {
        assertEquals("My Video.mp4", FileNames.fromUrl("https://x.com/a/b/My%20Video.mp4?x=1#t"))
        assertNull(FileNames.fromUrl("https://x.com/"))
        assertNull(FileNames.fromUrl("https://x.com"))
    }

    @Test
    fun ensureExtension() {
        assertEquals("video.mp4", FileNames.ensureExtension("video", "video/mp4"))
        assertEquals("video.mp4", FileNames.ensureExtension("video.mp4", "video/mp4"))
        assertEquals("download.mp4", FileNames.ensureExtension("download.php", "video/mp4"))
        assertEquals("file", FileNames.ensureExtension("file", "application/octet-stream"))
    }

    @Test
    fun resolvePrefersHeaderThenUrl() {
        assertEquals(
            "From Header.mkv",
            FileNames.resolve("attachment; filename=\"From Header.mkv\"", "https://x.com/f.bin", "application/octet-stream"),
        )
        assertEquals("clip.mp4", FileNames.resolve(null, "https://x.com/clip", "video/mp4"))
    }

    @Test
    fun sanitizeIsTheSingleRule() {
        // The sanitize vs sanitizeFileName divergence is resolved (P3):
        // both spellings give the same answer, including reserved names.
        listOf("a/b:c.mp4", "CON.mp4", "  spaced name  ", "///", "فيديو.mp4").forEach { raw ->
            assertEquals(sanitizeFileName(raw), FileNames.sanitize(raw))
        }
    }

    @Test
    fun titleNameGetsExtensionFromContentType() {
        assertEquals(
            "Tom & Jerry Ep 1.mp4",
            FileNames.fromTitle("Tom & Jerry: Ep 1", "https://cdn.x/12345", "video/mp4"),
        )
        assertEquals(
            "Clip.mp4",
            FileNames.fromTitle("Clip", "https://cdn.x/a/b.mp4", "application/octet-stream"),
        )
    }
}
