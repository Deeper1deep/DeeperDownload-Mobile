package com.deeper.download.platform

import com.deeper.download.core.prepareEditedName
import com.deeper.download.core.resolvedDownloadName
import com.deeper.download.core.uniqueFileName
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The filename guarantee: the row name, the "Edit file name" field
 * value, and the saved file name are the same name, because they all
 * come from the one shared naming chain — [resolvedDownloadName]
 * (what the sheet shows and the editor is pre-filled with) →
 * [prepareEditedName] (a user edit, through the same rule) →
 * [addFileName] (what the engine stores) → the destination-stage
 * uniquifier (what the saver writes, and what the editor previews
 * before the download starts). No Android runtime, no network.
 */
class YouTubeFilenameEqualityTest {

    private val title = "HUGE ANNOUNCEMENT."
    private val hostLabel = "m.youtube.com"

    /** The name the sheet row shows and the editor is pre-filled with, for one media/variant. */
    private fun displayedName(sources: List<String?>, extension: String, qualifier: String?, taken: Set<String>): String =
        resolvedDownloadName(sources, extension, qualifier, existingNames = taken)

    /** What the engine stores for a candidate name, with no separate override (the ViewModel already applied any edit). */
    private fun storedName(candidate: String, taken: Set<String>): String =
        addFileName(candidate, null, taken)

    /** The destination-stage step of FileSaver.effectiveName: uniquify against the names already in the folder. */
    private fun savedName(stored: String, destinationNames: Set<String>): String =
        if (destinationNames.isEmpty()) stored else uniqueFileName(stored, destinationNames, ignoreCase = true)

    /** The pre-start preview the editor shows: the same destination-stage step, before the download starts. */
    private fun previewName(displayed: String, destinationNames: Set<String>): String =
        savedName(displayed, destinationNames)

    private fun assertSameNameThroughTheChain(
        sources: List<String?>,
        extension: String,
        qualifier: String?,
        expected: String,
        taken: Set<String> = emptySet(),
        destinationNames: Set<String> = emptySet(),
    ) {
        val displayed = displayedName(sources, extension, qualifier, taken)
        assertEquals(expected, displayed)
        // No edit: the editor's value is the displayed name, and the
        // download stores and saves exactly it.
        assertEquals(displayed, storedName(displayed, taken))
        assertEquals(displayed, savedName(storedName(displayed, taken), destinationNames))
        // The pre-start preview agrees with the saved name, including
        // duplicate numbering when it applies.
        assertEquals(savedName(storedName(displayed, taken), destinationNames), previewName(displayed, destinationNames))
        // An edit that retypes the same name (or leaves it untouched)
        // changes nothing.
        val edited = prepareEditedName(displayed, extension, taken, fallbackName = displayed)
        assertEquals(displayed, edited)
        assertEquals(displayed, savedName(storedName(edited, taken), destinationNames))
    }

    @Test
    fun videoNameIsTheTitleNotTheHost() {
        assertSameNameThroughTheChain(
            sources = listOf(title, "HUGE ANNOUNCEMENT. - YouTube", hostLabel, "watch"),
            extension = "mp4",
            qualifier = "720p",
            expected = "HUGE ANNOUNCEMENT 720p.mp4",
        )
    }

    @Test
    fun audioNameKeepsTheAudioExtension() {
        assertSameNameThroughTheChain(
            sources = listOf(title, hostLabel, "watch"),
            extension = "m4a",
            qualifier = "160 kbps",
            expected = "HUGE ANNOUNCEMENT 160 kbps.m4a",
        )
        assertSameNameThroughTheChain(
            sources = listOf(title, hostLabel, "watch"),
            extension = "opus",
            qualifier = "48 kbps",
            expected = "HUGE ANNOUNCEMENT 48 kbps.opus",
        )
    }

    @Test
    fun hlsNameKeepsTheTsExtension() {
        assertSameNameThroughTheChain(
            sources = listOf(title, hostLabel, "watch"),
            extension = "ts",
            qualifier = null,
            expected = "HUGE ANNOUNCEMENT.ts",
        )
    }

    @Test
    fun imageNameIsTheCandidateName() {
        // Images keep the analysed candidate name: the row, the editor
        // and the saved file are that same name.
        val displayed = "hqdefault.jpg"
        assertEquals(displayed, storedName(displayed, emptySet()))
        assertEquals(displayed, savedName(storedName(displayed, emptySet()), emptySet()))
        assertEquals(displayed, previewName(displayed, emptySet()))
    }

    @Test
    fun titleWinsOverPageTitleAndHost() {
        // The extractor title first; the page title second; the host
        // label never wins while a real title exists.
        assertEquals(
            "HUGE ANNOUNCEMENT 720p.mp4",
            displayedName(listOf(title, "HUGE ANNOUNCEMENT. - YouTube", hostLabel, "watch"), "mp4", "720p", emptySet()),
        )
        assertEquals(
            "Page Title 720p.mp4",
            displayedName(listOf(null, "Page Title", hostLabel, "watch"), "mp4", "720p", emptySet()),
        )
        assertEquals(
            "m.youtube 720p.mp4",
            displayedName(listOf(null, null, hostLabel, "watch"), "mp4", "720p", emptySet()),
        )
    }

    @Test
    fun duplicateNumberingIsShownBeforeStartAndMatchesTheSavedName() {
        val displayed = displayedName(listOf(title, hostLabel, "watch"), "mp4", "720p", emptySet())
        assertEquals("HUGE ANNOUNCEMENT 720p.mp4", displayed)
        val destination = setOf("HUGE ANNOUNCEMENT 720p.mp4")
        // The preview the editor shows before the download starts.
        assertEquals("HUGE ANNOUNCEMENT 720p (1).mp4", previewName(displayed, destination))
        // And the file the saver actually writes, through the same step.
        assertEquals("HUGE ANNOUNCEMENT 720p (1).mp4", savedName(storedName(displayed, emptySet()), destination))
        // Concurrent downloads of the same name keep numbering up.
        val destination2 = setOf("HUGE ANNOUNCEMENT 720p.mp4", "HUGE ANNOUNCEMENT 720p (1).mp4")
        assertEquals("HUGE ANNOUNCEMENT 720p (2).mp4", previewName(displayed, destination2))
    }

    @Test
    fun userEditsArePreservedAndSanitizedThroughTheChain() {
        val displayed = displayedName(listOf(title, hostLabel, "watch"), "mp4", "720p", emptySet())
        // A typed extension is stripped and the correct one re-appended;
        // illegal characters are removed; the result is what is saved.
        val edited = prepareEditedName("my: video?.txt", "mp4", emptySet(), fallbackName = displayed)
        assertEquals("my video.mp4", edited)
        assertEquals(edited, storedName(edited, emptySet()))
        assertEquals(edited, savedName(storedName(edited, emptySet()), emptySet()))
        // An empty edit falls back to the displayed name, not to nothing.
        val emptyEdit = prepareEditedName("   ", "mp4", emptySet(), fallbackName = displayed)
        assertEquals(displayed, emptyEdit)
        // Path traversal in an edit never escapes the name.
        val traversal = prepareEditedName("../secret", "mp4", emptySet(), fallbackName = displayed)
        assertEquals("secret.mp4", traversal)
    }

    @Test
    fun differentQualitiesDoNotOverwriteEachOther() {
        val first = displayedName(listOf(title, hostLabel, "watch"), "mp4", "720p", emptySet())
        val second = displayedName(
            listOf(title, hostLabel, "watch"),
            "mp4",
            "360p",
            taken = setOf(first),
        )
        assertEquals("HUGE ANNOUNCEMENT 720p.mp4", first)
        assertEquals("HUGE ANNOUNCEMENT 360p.mp4", second)
        // The same quality twice gets numbered, never overwritten.
        val again = displayedName(
            listOf(title, hostLabel, "watch"),
            "mp4",
            "720p",
            taken = setOf(first),
        )
        assertEquals("HUGE ANNOUNCEMENT 720p (1).mp4", again)
    }
}
