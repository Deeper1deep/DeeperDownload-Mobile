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

    @Test
    fun reservedDeviceNamesArePrefixed() {
        assertEquals("_CON.mp4", sanitizeFileName("CON.mp4"))
        assertEquals("_com1", sanitizeFileName("com1"))
        assertEquals("_nul.txt", sanitizeFileName("nul.txt"))
        assertEquals("CONSOLE.mp4", sanitizeFileName("CONSOLE.mp4"))
        assertEquals("_AUX (1).mp4", uniqueFileName("_AUX.mp4", setOf("_AUX.mp4")))
    }

    @Test
    fun traversalCannotEscapeTheFolder() {
        val name = sanitizeFileName("../../etc/passwd")
        assertEquals("etcpasswd", name)
        assertEquals("download", sanitizeFileName(".."))
        assertEquals("download", sanitizeFileName("../.."))
        assertEquals("a..b", sanitizeFileName("a/../b"))
    }

    @Test
    fun cleanFileNameHasNoFallback() {
        assertEquals("", cleanFileName("///"))
        assertEquals("", cleanFileName("   "))
        assertEquals("name.mp4", cleanFileName("  name.mp4  "))
    }

    @Test
    fun uniqueNameCanCompareWithoutCase() {
        assertEquals("Video (1).mp4", uniqueFileName("Video.mp4", setOf("video.mp4"), ignoreCase = true))
        assertEquals("Video.mp4", uniqueFileName("Video.mp4", setOf("video.mp4")))
    }

    @Test
    fun withCorrectExtensionStripsTheTypedExtension() {
        assertEquals("my video.mp4", withCorrectExtension("my video.txt", "mp4"))
        assertEquals("video.mp4", withCorrectExtension("video.MP4", "mp4"))
        assertEquals("video.mp4", withCorrectExtension("video.mp4.mp4", "mp4"))
        assertEquals("archive.tar.mp4", withCorrectExtension("archive.tar.gz", "mp4"))
        assertEquals("notes", withCorrectExtension("notes.txt", ""))
        assertEquals("", withCorrectExtension("///", "mp4"))
    }

    @Test
    fun prepareEditedNameCorrectsExtensionAndUniquifies() {
        assertEquals("my video.mp4", prepareEditedName("my video.txt", "mp4"))
        assertEquals("video (1).mp4", prepareEditedName("video", "mp4", setOf("video.mp4")))
        assertEquals("Title.mp4", prepareEditedName("   ", "mp4", fallbackName = "Title.mp4"))
        assertEquals("فيلم جديد.mp4", prepareEditedName("فيلم جديد.txt", "mp4"))
        assertEquals("video.mp4", prepareEditedName("video.mp4.mp4", "mp4"))
    }

    @Test
    fun prepareEditedNameFallsBackToTheTimestampWhenNothingIsUsable() {
        val name = prepareEditedName("///", "mp4", fallbackName = "...")
        assertTrue(name.startsWith("video-"))
        assertTrue(name.endsWith(".mp4"))
    }

    @Test
    fun timestampFallbackNameIsDeterministicInUtc() {
        assertEquals("video-19700101-000000.mp4", timestampFallbackName("mp4", 0L))
        assertEquals("video-19700101-000000", timestampFallbackName("", 0L))
        assertEquals(
            "video-19700101-000000 (1).mp4",
            timestampFallbackName("mp4", 0L, setOf("video-19700101-000000.mp4")),
        )
    }

    @Test
    fun resolvedDownloadNameFollowsTheMandatedPriority() {
        assertEquals("My Title.mp4", resolvedDownloadName(listOf("My Title", "Meta", "clip.mp4"), "mp4"))
        assertEquals("Meta Title.mp4", resolvedDownloadName(listOf("", "Meta Title", "clip.mp4"), "mp4"))
        assertEquals("clip.mp4", resolvedDownloadName(listOf(null, null, "clip.mp4"), "mp4"))
        assertEquals("Title 720p.mp4", resolvedDownloadName(listOf("Title"), "mp4", qualifier = "720p"))
    }

    @Test
    fun resolvedDownloadNameUsesTheTimestampOnlyAsALastResort() {
        assertEquals(
            "video-19700101-000000.mp4",
            resolvedDownloadName(listOf(null, "  ", "///"), "mp4", nowMillis = 0L),
        )
        assertEquals(
            "video-19700101-000000.ts",
            resolvedDownloadName(listOf(null, null, null), "ts", nowMillis = 0L),
        )
    }

    @Test
    fun urlFileNameExtractsTheLastSegment() {
        assertEquals("My Video.mp4", urlFileName("https://x.com/a/b/My%20Video.mp4?x=1#t"))
        assertEquals("b", urlFileName("https://cdn.example.com/a/b?token=1"))
        assertEquals(null, urlFileName("https://x.com/"))
    }
}
