package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RenameLogicTest {

    @Test
    fun keepsTheCurrentExtension() {
        assertEquals("holiday.mp4", renamedFileName("movie.mp4", "holiday", emptySet()))
    }

    @Test
    fun typedExtensionIsNotDoubled() {
        assertEquals("holiday.mp4", renamedFileName("movie.mp4", "holiday.mp4", emptySet()))
        assertEquals("holiday.mp4", renamedFileName("movie.mp4", "holiday.MP4", emptySet()))
    }

    @Test
    fun blankOrUnchangedIsANoOp() {
        assertNull(renamedFileName("movie.mp4", "   ", emptySet()))
        assertNull(renamedFileName("movie.mp4", "movie", emptySet()))
        assertNull(renamedFileName("movie.mp4", "movie.mp4", emptySet()))
    }

    @Test
    fun illegalCharactersAreRemoved() {
        assertEquals("my file.mp4", renamedFileName("movie.mp4", "my: file?", emptySet()))
    }

    @Test
    fun nameOfOnlyIllegalCharactersFallsBack() {
        assertEquals("download.mp4", renamedFileName("movie.mp4", "***", emptySet()))
    }

    @Test
    fun collisionsGetANumberedSuffix() {
        assertEquals(
            "holiday (1).mp4",
            renamedFileName("movie.mp4", "holiday", setOf("holiday.mp4")),
        )
        assertEquals(
            "holiday (2).mp4",
            renamedFileName("movie.mp4", "holiday", setOf("holiday.mp4", "holiday (1).mp4")),
        )
    }

    @Test
    fun ownCurrentNameInTheExistingSetDoesNotForceASuffix() {
        // Renaming "a.mp4" to a cleaned-up spelling of itself is a real rename,
        // not a collision with itself.
        assertEquals("a b.mp4", renamedFileName("a  b.mp4", "a b", setOf("a  b.mp4")))
    }

    @Test
    fun fileWithoutExtensionStaysExtensionless() {
        assertEquals("notes", renamedFileName("README", "notes", emptySet()))
        assertNull(renamedFileName("README", "README", emptySet()))
    }

    @Test
    fun reservedDeviceNameIsPrefixed() {
        assertEquals("_CON.mp4", renamedFileName("movie.mp4", "CON", emptySet()))
    }

    @Test
    fun trailingDotsAreTrimmed() {
        assertEquals("holiday.mp4", renamedFileName("movie.mp4", "holiday.", emptySet()))
    }
}
