package com.deeper.download.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Only the pure planning half of the exporter is tested here
 * (`TorrentExportPlan`): where files would go and under what names.
 * The copying half (`TorrentExporter`) needs Android (Context,
 * MediaStore, Environment) and cannot run in a JVM test.
 */
class TorrentExportPlanTest {

    private val hash = "0123456789abcdef0123456789abcdef01234567"

    private fun record(
        name: String,
        multi: Boolean,
        files: List<TorrentFile>,
    ) = TorrentRecord(infoHash = hash, name = name, isMultiFile = multi, files = files, totalBytes = files.sumOf { it.size })

    @Test
    fun rootIsDeeperTorrents() {
        assertEquals("Deeper/Torrents", TorrentExportPlan.ROOT)
    }

    @Test
    fun folderNames() {
        // A multi-file torrent exports into a folder with its own name.
        assertEquals("Show", TorrentExportPlan.folderName(record("Show", multi = true, files = listOf(TorrentFile("a.mkv", 1)))))
        // A single-file torrent drops its extension, so the file is not doubled up:
        // Torrents/Movie/Movie.mkv, not Torrents/Movie.mkv/Movie.mkv.
        assertEquals("Movie", TorrentExportPlan.folderName(record("Movie.mkv", multi = false, files = listOf(TorrentFile("Movie.mkv", 1)))))
        assertEquals("Movie", TorrentExportPlan.folderName(record("Movie", multi = false, files = listOf(TorrentFile("Movie", 1)))))
        // A leading dot is not an extension.
        assertEquals(".mkv", TorrentExportPlan.folderName(record(".mkv", multi = false, files = listOf(TorrentFile(".mkv", 1)))))
        // A stem that sanitizes to nothing falls back to the hash-based name.
        assertEquals("torrent-" + hash.take(8), TorrentExportPlan.folderName(record("...", multi = false, files = listOf(TorrentFile("...", 1)))))
    }

    @Test
    fun multiFilePlan() {
        val plan = TorrentExportPlan.build(
            record(
                "Show", multi = true,
                files = listOf(
                    TorrentFile("Season 1/ep1.mkv", 10),
                    TorrentFile("Season 1/ep2.mkv", 20),
                    TorrentFile("notes.txt", 5),
                ),
            ),
        )
        assertEquals("Show", plan.folder)
        assertEquals(35L, plan.totalBytes)
        assertEquals(3, plan.items.size)
        val ep1 = plan.items[0]
        assertEquals("Show/Season 1/ep1.mkv", ep1.sourceRelative) // multi-file sources live under the torrent name
        assertEquals("Season 1", ep1.subDir)
        assertEquals("ep1.mkv", ep1.fileName)
        assertEquals("", plan.items[2].subDir)
        assertEquals("Deeper/Torrents/Show/Season 1", TorrentExportPlan.relativeDir(plan.folder, ep1))
        assertEquals("Deeper/Torrents/Show", TorrentExportPlan.relativeDir(plan.folder, plan.items[2]))
    }

    @Test
    fun singleFilePlan() {
        val plan = TorrentExportPlan.build(record("Movie.mkv", multi = false, files = listOf(TorrentFile("Movie.mkv", 7))))
        assertEquals("Movie", plan.folder)
        val item = plan.items.single()
        assertEquals("Movie.mkv", item.sourceRelative) // no name prefix for single-file torrents
        assertEquals("", item.subDir)
        assertEquals("Deeper/Torrents/Movie", TorrentExportPlan.relativeDir(plan.folder, item))
    }

    @Test
    fun unsafePlansAreRefused() {
        // No file list yet.
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("Show", multi = true, files = emptyList()))
        }
        // A path climbing out of the folder.
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("Show", multi = true, files = listOf(TorrentFile("../evil.mkv", 1))))
        }
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("Show", multi = true, files = listOf(TorrentFile("a/../../evil.mkv", 1))))
        }
        // A backslash inside a part (a separator on some systems).
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("Show", multi = true, files = listOf(TorrentFile("a\\b.mkv", 1))))
        }
        // A torrent name that is itself a path.
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("a/b", multi = true, files = listOf(TorrentFile("f.mkv", 1))))
        }
        // An empty path part.
        assertThrows(ExportException::class.java) {
            TorrentExportPlan.build(record("Show", multi = true, files = listOf(TorrentFile("a//b.mkv", 1))))
        }
    }

    @Test
    fun safePartRules() {
        assertTrue(TorrentExportPlan.isSafePart("Season 1"))
        assertTrue(TorrentExportPlan.isSafePart("épisode 2.mkv"))
        assertTrue(!TorrentExportPlan.isSafePart(""))
        assertTrue(!TorrentExportPlan.isSafePart(".."))
        assertTrue(!TorrentExportPlan.isSafePart("."))
        assertTrue(!TorrentExportPlan.isSafePart("a/b"))
    }
}
