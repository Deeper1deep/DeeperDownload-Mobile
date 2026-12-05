package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleFileNameTest {

    @Test
    fun titleBecomesTheName() {
        assertEquals("My Great Video.mp4", titleFileName("My Great Video", null, "mp4"))
        assertEquals("My Great Video 720p.mp4", titleFileName("My Great Video", null, "mp4", qualifier = "720p"))
    }

    @Test
    fun illegalCharactersAreRemoved() {
        assertEquals("AB CD.mp4", titleFileName("""A/B: C*D?""", null, "mp4"))
        assertEquals("اسم الفيديو.mp4", titleFileName("اسم الفيديو", null, "mp4"))
    }

    @Test
    fun extensionInTheTitleIsNotDoubled() {
        assertEquals("Movie.mp4", titleFileName("Movie.mp4", null, "mp4"))
        assertEquals("Movie.webm", titleFileName("Movie.mp4", null, "webm"))
        // A dotted title that is not an extension keeps its dots.
        assertEquals("Dr. No.mp4", titleFileName("Dr. No", null, "mp4"))
    }

    @Test
    fun blankTitleFallsBack() {
        assertEquals("page label.mp4", titleFileName("", "page label", "mp4"))
        assertEquals("video.mp4", titleFileName(null, null, "mp4"))
        assertEquals("video.mp4", titleFileName("///", null, "mp4"))
    }

    @Test
    fun collisionsGetNumbered() {
        val existing = setOf("My Video.mp4", "My Video (1).mp4")
        assertEquals("My Video (2).mp4", titleFileName("My Video", null, "mp4", existingNames = existing))
        assertEquals("My Video.mp4", titleFileName("My Video", null, "mp4", existingNames = emptySet()))
    }

    @Test
    fun longTitlesAreCappedKeepingTheExtension() {
        val name = titleFileName("x".repeat(300), null, "mp4", qualifier = "1080p")
        assertTrue(name.length <= 120)
        assertTrue(name.endsWith(" 1080p.mp4"))
    }

    @Test
    fun extensionMayBeBlankOrDotted() {
        assertEquals("Title", titleFileName("Title", null, ""))
        assertEquals("Title.mp4", titleFileName("Title", null, ".mp4"))
    }

    @Test
    fun reservedDeviceTitleIsPrefixed() {
        assertEquals("_CON.mp4", titleFileName("CON", null, "mp4"))
        assertEquals("_CON 720p.mp4", titleFileName("CON", null, "mp4", qualifier = "720p"))
    }
}
