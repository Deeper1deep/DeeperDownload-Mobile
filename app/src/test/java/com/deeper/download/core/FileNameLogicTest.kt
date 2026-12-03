package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameLogicTest {
    @Test
    fun removesIllegalCharacters() {
        assertEquals("abcdefghij.mp4", sanitizeFileName("a/b\\c:d*e?f\"g<h>i|j.mp4"))
        assertEquals("video.mp4", sanitizeFileName("video?.mp4"))
    }

    @Test
    fun removesControlCharacters() {
        assertEquals("abcd.mp4", sanitizeFileName("a\u0000b\u001Fc\u007Fd.mp4"))
        // A tab is a control character, so it is removed, not turned into a space.
        assertEquals("ab.mp4", sanitizeFileName("a\tb.mp4"))
    }

    @Test
    fun trimsSpacesAndDotsAtTheEnds() {
        assertEquals("name.mp4", sanitizeFileName("  ..name.mp4..  "))
        assertEquals("file", sanitizeFileName(".file."))
    }

    @Test
    fun collapsesRepeatedSpaces() {
        assertEquals("my file name.mp4", sanitizeFileName("my    file   name.mp4"))
    }

    @Test
    fun keepsArabicAndUnicode() {
        assertEquals("فيلم جديد.mp4", sanitizeFileName("فيلم جديد.mp4"))
        assertEquals("movie فيلم 2024.mp4", sanitizeFileName("movie فيلم 2024.mp4"))
        assertEquals("café – résumé.pdf", sanitizeFileName("café – résumé.pdf"))
    }

    @Test
    fun fallsBackToDownloadWhenNothingIsLeft() {
        assertEquals("download", sanitizeFileName(""))
        assertEquals("download", sanitizeFileName("   "))
        assertEquals("download", sanitizeFileName("..."))
        assertEquals("download", sanitizeFileName("///"))
        assertEquals("download", sanitizeFileName("\u0000\u0001"))
    }

    @Test
    fun capsAt120KeepingTheExtension() {
        val capped = sanitizeFileName("a".repeat(200) + ".mp4")
        assertEquals(120, capped.length)
        assertTrue(capped.endsWith(".mp4"))
        val noExt = sanitizeFileName("b".repeat(200))
        assertEquals(120, noExt.length)
        // Exactly at the cap is untouched.
        val exact = "c".repeat(116) + ".mp4"
        assertEquals(exact, sanitizeFileName(exact))
    }

    @Test
    fun uniqueNameWhenFree() {
        assertEquals("video.mp4", uniqueFileName("video.mp4", emptySet()))
        assertEquals("video.mp4", uniqueFileName("video.mp4", setOf("other.mp4")))
    }

    @Test
    fun uniqueNameAddsCounterBeforeTheExtension() {
        assertEquals("video (1).mp4", uniqueFileName("video.mp4", setOf("video.mp4")))
        assertEquals(
            "video (2).mp4",
            uniqueFileName("video.mp4", setOf("video.mp4", "video (1).mp4")),
        )
        // A gap is filled first.
        assertEquals(
            "video (1).mp4",
            uniqueFileName("video.mp4", setOf("video.mp4", "video (2).mp4")),
        )
    }

    @Test
    fun uniqueNameWithoutExtension() {
        assertEquals("notes (1)", uniqueFileName("notes", setOf("notes")))
        assertEquals("notes (2)", uniqueFileName("notes", setOf("notes", "notes (1)")))
    }
}
