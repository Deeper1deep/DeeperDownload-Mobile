package com.deeper.download.core

import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.DownloadStore
import com.deeper.download.platform.addFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The filename feature end to end (P3/P4): the mandated priority, the
 * user's edit, the engine's defensive naming, and persistence — as one
 * composed journey through the shared helpers, not one helper at a
 * time. The single-helper rules themselves are pinned in
 * [FileNameLogicTest], [TitleFileNameTest] and [FileNamesTest].
 */
class FilenameFeatureTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun sheetJourneyFromTitleThroughEditToTheStoredName() {
        // The sheet's default: extracted title first, quality qualifier
        // before the extension, illegal characters removed, no doubled
        // extension. Both naming entry points must agree on it.
        val defaultName =
            resolvedDownloadName(
                listOf("My Film: Part 1?", "Clip Title", "clip.mp4"),
                "mp4",
                qualifier = "720p",
            )
        assertEquals("My Film Part 1 720p.mp4", defaultName)
        assertEquals(
            defaultName,
            titleFileName("My Film: Part 1?", "Clip Title", "mp4", qualifier = "720p"),
        )

        // The user's edit: a typed wrong extension is corrected, the
        // name is uniquified against the downloads already stored, and
        // the corrected name is what the sheet shows back.
        val edited =
            prepareEditedName(
                "my film.txt",
                "mp4",
                existingNames = setOf(defaultName),
                fallbackName = defaultName,
            )
        assertEquals("my film.mp4", edited)
        assertTrue("an edit must not silently keep the default", edited != defaultName)

        // No edit at all keeps the default name verbatim.
        assertEquals(
            defaultName,
            prepareEditedName("   ", "mp4", fallbackName = defaultName),
        )
    }

    @Test
    fun addLinkJourneyThroughTheEnginesDefensiveNaming() {
        // Add-Link resolves the name from the server header first.
        val resolved =
            FileNames.resolve(
                "attachment; filename=\"Report 2024.pdf\"",
                "https://cdn.example.com/dl?id=9",
                "application/pdf",
            )
        assertEquals("Report 2024.pdf", resolved)
        assertEquals("Report 2024.pdf", sanitizedCandidateName(resolved))

        // The engine's add-time rule: a hostile override (traversal +
        // wrong extension) is sanitized, given the candidate's correct
        // extension, and uniquified — it can never escape the folder
        // or misrepresent the format.
        val taken = setOf("Report 2024.pdf")
        val stored = addFileName(resolved, "../../evil.txt", taken)
        assertEquals("evil.pdf", stored)
        assertFalse("no path separator may survive", stored.contains('/'))
        assertFalse("no traversal may survive", stored.contains(".."))

        // With no override, the same candidate is uniquified instead.
        assertEquals("Report 2024 (1).pdf", addFileName(resolved, null, taken))
    }

    @Test
    fun timestampFallbackFiresOnlyWhenNoBetterNameExists() {
        // Every source blank or unusable: the deterministic UTC
        // timestamp fallback, uniquified when already taken.
        assertEquals(
            "video-19700101-000000.mp4",
            resolvedDownloadName(listOf(null, "   ", "///"), "mp4", nowMillis = 0L),
        )
        assertEquals(
            "video-19700101-000000 (1).mp4",
            resolvedDownloadName(
                listOf(null, "   ", "///"),
                "mp4",
                existingNames = setOf("video-19700101-000000.mp4"),
                nowMillis = 0L,
            ),
        )
        // A usable later source still beats the timestamp.
        assertEquals(
            "clip.mp4",
            resolvedDownloadName(listOf(null, "///", "clip.mp4"), "mp4", nowMillis = 0L),
        )
    }

    @Test
    fun editedNameSurvivesTheStoreRoundTrip() {
        val edited = prepareEditedName("My: Movie?.txt", "mp4", fallbackName = "Movie.mp4")
        assertEquals("My Movie.mp4", edited)
        val file: File = tmp.root.resolve("downloads.json")
        val store = DownloadStore(file)
        store.save(
            listOf(
                DownloadItem(
                    id = 1,
                    url = "https://cdn.example.com/movie.mp4",
                    fileName = edited,
                    mimeType = "video/mp4",
                    category = FileCategory.VIDEO,
                    totalBytes = 1000,
                    downloadedBytes = 0,
                    status = DownloadStatus.QUEUED,
                    connections = 4,
                    createdAt = 42,
                ),
            ),
        )
        val restored = DownloadStore(file).load()
        assertEquals(1, restored.size)
        assertEquals("the edited name is the stored name", edited, restored.single().fileName)
        assertEquals("https://cdn.example.com/movie.mp4", restored.single().url)
    }
}
