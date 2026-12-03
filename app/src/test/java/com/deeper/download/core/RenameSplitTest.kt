package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RenameSplitTest {

    @Test
    fun normalNameSplitsAtTheLastDot() {
        assertEquals("video" to ".mp4", splitNameExtension("video.mp4"))
    }

    @Test
    fun noExtensionGivesAnEmptySuffix() {
        assertEquals("notes" to "", splitNameExtension("notes"))
    }

    @Test
    fun leadingDotIsPartOfTheName() {
        assertEquals(".hidden" to "", splitNameExtension(".hidden"))
    }

    @Test
    fun multipleDotsSplitAtTheLastOne() {
        assertEquals("archive.tar" to ".gz", splitNameExtension("archive.tar.gz"))
    }

    @Test
    fun splitAndRenameAgree() {
        // The dialog edits the base from splitNameExtension; renamedFileName
        // must reattach the same extension the split showed.
        val (base, _) = splitNameExtension("video.mp4")
        assertEquals("renamed.mp4", renamedFileName("video.mp4", base.replace("video", "renamed"), emptySet()))
    }
}
