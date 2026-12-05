package com.deeper.download.torrent

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Regression tests for the torrent export folder naming and the checks before anything is deleted. */
class ExportLocationTest {

    private lateinit var base: File
    private lateinit var root: File

    @Before
    fun setUp() {
        base = Files.createTempDirectory("export-location").toFile().canonicalFile
        root = File(base, "Download/Deeper/Torrents").also { it.mkdirs() }
    }

    @After
    fun tearDown() {
        base.deleteRecursively()
    }

    private val hashA = "a".repeat(40)
    private val hashB = "b".repeat(40)

    private fun exportFolder(name: String): File = File(root, name).also { it.mkdirs() }

    // ---- unique folders ----

    @Test
    fun twoTorrentsWithTheSameNameGetDifferentFolders() {
        val a = ExportLocation.uniqueFolderName("Movie", hashA)
        val b = ExportLocation.uniqueFolderName("Movie", hashB)
        assertNotEquals(a, b)
        assertEquals("Movie [aaaaaaaa]", a)
    }

    @Test
    fun theSameTorrentAlwaysGetsTheSameFolder() {
        assertEquals(
            ExportLocation.uniqueFolderName("Movie", hashA),
            ExportLocation.uniqueFolderName("Movie", hashA.uppercase()),
        )
    }

    @Test
    fun deletingOneTorrentsFolderNeverMatchesTheOthersRows() {
        val a = ExportLocation.uniqueFolderName("Movie", hashA)
        val b = ExportLocation.uniqueFolderName("Movie", hashB)
        assertTrue(ExportLocation.belongsToFolder(ExportLocation.relativePathOf(a), a))
        assertTrue(ExportLocation.belongsToFolder(ExportLocation.relativePathOf(a) + "Extras/", a))
        assertFalse(ExportLocation.belongsToFolder(ExportLocation.relativePathOf(b), a))
    }

    @Test
    fun aFolderNameIsNotMatchedAsAPrefixOfAnother() {
        assertFalse(ExportLocation.belongsToFolder("Download/Deeper/Torrents/Show 2/", "Show"))
        assertFalse(ExportLocation.belongsToFolder("Download/Deeper/Torrents/Show (1)/", "Show"))
        assertTrue(ExportLocation.belongsToFolder("Download/Deeper/Torrents/Show/", "Show"))
        assertFalse(ExportLocation.belongsToFolder(null, "Show"))
        assertFalse(ExportLocation.belongsToFolder("Download/Other/Show/", "Show"))
    }

    @Test
    fun likeWildcardsInANameAreEscaped() {
        assertEquals("100\\% a\\_b\\\\c", ExportLocation.escapeLike("100% a_b\\c"))
    }

    // ---- parsing the stored path ----

    @Test
    fun parsesPublicAndAbsolutePaths() {
        assertEquals(
            ExportLocation.Parsed.Public("Movie [aaaaaaaa]"),
            ExportLocation.parse("Download/Deeper/Torrents/Movie [aaaaaaaa]"),
        )
        assertEquals(ExportLocation.Parsed.Absolute("/x/y"), ExportLocation.parse("/x/y"))
    }

    @Test
    fun rejectsPathsThisAppCouldNotHaveWritten() {
        assertNull(ExportLocation.parse(null))
        assertNull(ExportLocation.parse(""))
        assertNull(ExportLocation.parse("   "))
        assertNull(ExportLocation.parse("Download/Deeper/Torrents/"))
        assertNull(ExportLocation.parse("Download/Deeper/Torrents/.."))
        assertNull(ExportLocation.parse("Download/Deeper/Torrents/../../Pictures"))
        assertNull(ExportLocation.parse("Download/Deeper/Torrents/a/b"))
        assertNull(ExportLocation.parse("Download/Movies/Show"))
        assertNull(ExportLocation.parse("Pictures"))
    }

    // ---- legacy (Android 7-9) delete guard ----

    @Test
    fun aFolderDirectlyInsideTheRootMayBeDeleted() {
        val dir = exportFolder("Movie [aaaaaaaa]")
        assertEquals(dir, ExportLocation.legacyDeleteDir("Download/Deeper/Torrents/Movie [aaaaaaaa]", root, emptyList()))
        assertEquals(dir, ExportLocation.legacyDeleteDir(dir.path, root, emptyList()))
    }

    @Test
    fun theRootItselfIsNeverDeleted() {
        assertNull(ExportLocation.legacyDeleteDir(root.path, root, emptyList()))
        assertNull(ExportLocation.legacyDeleteDir(root.parentFile.path, root, emptyList()))
        assertNull(ExportLocation.legacyDeleteDir(base.path, root, emptyList()))
    }

    @Test
    fun pathsOutsideTheRootAreRefused() {
        val outside = File(base, "Download/Pictures").also { it.mkdirs() }
        assertNull(ExportLocation.legacyDeleteDir(outside.path, root, emptyList()))
        val sibling = File(base, "Download/Deeper/Torrents2/x").also { it.mkdirs() }
        assertNull(ExportLocation.legacyDeleteDir(sibling.path, root, emptyList()))
    }

    @Test
    fun traversalThroughDotDotIsRefused() {
        exportFolder("Movie")
        val pictures = File(base, "Download/Pictures").also { it.mkdirs() }
        assertNull(ExportLocation.legacyDeleteDir("${root.path}/Movie/../../../Pictures", root, emptyList()))
        assertTrue(pictures.exists())
    }

    @Test
    fun aNestedFolderIsRefusedBecauseOnlyTheTorrentFolderQualifies() {
        val nested = File(exportFolder("Movie"), "Extras").also { it.mkdirs() }
        assertNull(ExportLocation.legacyDeleteDir(nested.path, root, emptyList()))
    }

    @Test
    fun aSymlinkInsideTheRootIsRefusedAndItsTargetSurvives() {
        val target = File(base, "Download/Pictures").also { it.mkdirs() }
        File(target, "photo.jpg").writeText("keep")
        val link = File(root, "Movie")
        Files.createSymbolicLink(link.toPath(), target.toPath())
        assertNull(ExportLocation.legacyDeleteDir(link.path, root, emptyList()))
        assertTrue(File(target, "photo.jpg").exists())
    }

    @Test
    fun aMissingPublicRootRefusesRelativePaths() {
        assertNull(ExportLocation.legacyDeleteDir("Download/Deeper/Torrents/Movie", null, emptyList()))
    }

    @Test
    fun appStorageRootsAreAcceptedForAbsolutePaths() {
        val own = File(base, "app/Deeper/Torrents").also { it.mkdirs() }
        val dir = File(own, "Movie [bbbbbbbb]").also { it.mkdirs() }
        assertEquals(dir, ExportLocation.legacyDeleteDir(dir.path, root, listOf(own)))
    }

    // ---- deleting ----

    @Test
    fun deleteTreeRemovesOnlyTheFolderAndLeavesNeighboursAlone() {
        val a = exportFolder("Movie [aaaaaaaa]")
        File(a, "sub").mkdirs()
        File(a, "sub/file.bin").writeText("a")
        val b = exportFolder("Movie [bbbbbbbb]")
        File(b, "file.bin").writeText("b")
        assertTrue(ExportLocation.deleteTree(a))
        assertFalse(a.exists())
        assertTrue(File(b, "file.bin").exists())
    }

    @Test
    fun deleteTreeDoesNotFollowASymlinkOutOfTheFolder() {
        val outside = File(base, "Download/Pictures").also { it.mkdirs() }
        File(outside, "photo.jpg").writeText("keep")
        val dir = exportFolder("Movie")
        Files.createSymbolicLink(File(dir, "link").toPath(), outside.toPath())
        ExportLocation.deleteTree(dir)
        assertFalse(dir.exists())
        assertNotNull(outside.listFiles())
        assertTrue(File(outside, "photo.jpg").exists())
    }
}
