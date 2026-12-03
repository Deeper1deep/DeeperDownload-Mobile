package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The naming the engine's rename relies on: sanitize, keep the extension, avoid collisions. */
class RenameNamingTest {

    @Test
    fun plainRenameKeepsTheExtension() {
        assertEquals("holiday.mp4", renamedFileName("video.mp4", "holiday", emptySet()))
    }

    @Test
    fun typedExtensionIsNotDoubled() {
        assertEquals("holiday.mp4", renamedFileName("video.mp4", "holiday.mp4", emptySet()))
    }

    @Test
    fun illegalCharactersAreSanitized() {
        assertEquals("ab b.mp4", renamedFileName("video.mp4", "a/b: b", emptySet()))
    }

    @Test
    fun collisionGetsTheFirstFreeSuffix() {
        assertEquals(
            "holiday (2).mp4",
            renamedFileName("video.mp4", "holiday", setOf("holiday.mp4", "holiday (1).mp4")),
        )
    }

    @Test
    fun renamingToItselfIsANoOp() {
        assertNull(renamedFileName("video.mp4", "video", emptySet()))
        assertNull(renamedFileName("video.mp4", "video.mp4", emptySet()))
    }

    @Test
    fun blankInputIsANoOp() {
        assertNull(renamedFileName("video.mp4", "   ", emptySet()))
    }

    @Test
    fun nameMadeOnlyOfIllegalCharactersFallsBack() {
        assertEquals("download.mp4", renamedFileName("video.mp4", "///", emptySet()))
    }
}
