package com.deeper.download.torrent

import java.io.File

/**
 * Where a torrent's finished files live in the user's Download folder, and the checks that must
 * pass before anything there is deleted. Pure Kotlin so it can be unit-tested on a JVM; the Android
 * half (MediaStore, Environment) stays in [TorrentExporter].
 *
 * The rule behind all of it: deleting a torrent may only ever delete the one folder that torrent
 * was exported into, taken from the path stored with its record, and never anything outside the
 * Deeper torrents folder.
 */
object ExportLocation {

    /** The folder inside Downloads that holds every exported torrent. */
    const val ROOT = "Deeper/Torrents"

    /** The path a [Parsed.Public] export is stored under, relative to the storage root. */
    private const val PUBLIC_PREFIX = "Download/$ROOT/"

    sealed class Parsed {
        /** `Download/Deeper/Torrents/<folder>`: a folder in the public Downloads directory. */
        data class Public(val folder: String) : Parsed()

        /** An absolute path, written when the app could only use its own storage (Android 7-9). */
        data class Absolute(val path: String) : Parsed()
    }

    /**
     * A folder name unique to this torrent: its normal folder name plus the first eight characters
     * of the info-hash. Two different torrents with the same name can then never share a folder,
     * so removing one cannot touch the other's files.
     */
    fun uniqueFolderName(baseFolder: String, infoHash: String): String =
        "$baseFolder [${infoHash.lowercase().take(HASH_CHARS)}]"

    /** Reads the stored export path. Null when it is not something this app could have written. */
    fun parse(stored: String?): Parsed? {
        val path = stored?.trim().orEmpty()
        if (path.isEmpty()) return null
        if (path.startsWith("/")) return Parsed.Absolute(path)
        if (!path.startsWith(PUBLIC_PREFIX)) return null
        val folder = path.removePrefix(PUBLIC_PREFIX).trimEnd('/')
        return if (isSafeSegment(folder)) Parsed.Public(folder) else null
    }

    /** One plain folder name: no separators, no control characters, not "." or "..". */
    fun isSafeSegment(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }

    /** The MediaStore `RELATIVE_PATH` of an exported folder, with its trailing slash. */
    fun relativePathOf(folder: String): String = "$PUBLIC_PREFIX$folder/"

    /**
     * True when a MediaStore row's `RELATIVE_PATH` is [folder] itself or one of its subfolders.
     * Compared exactly, so "Show" never matches "Show 2" or "Show (1)".
     */
    fun belongsToFolder(relativePath: String?, folder: String): Boolean {
        if (relativePath == null || !isSafeSegment(folder)) return false
        return relativePath.startsWith(relativePathOf(folder))
    }

    /** Escapes `\`, `%` and `_` so a folder name can be used in a SQL LIKE pattern literally. */
    fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /**
     * The directory that may be deleted for a stored export path on Android 7-9, or null when it is
     * not safe to delete anything. [publicRoot] is `<Downloads>/Deeper/Torrents`; [otherRoots] are
     * the same folder in the app's own storage. A directory qualifies only when it is a real
     * directory (not a symbolic link) sitting directly inside one of those roots. The root itself,
     * its parents, siblings and anything reached through ".." never qualify.
     */
    fun legacyDeleteDir(stored: String?, publicRoot: File?, otherRoots: List<File>): File? {
        val roots: List<File>
        val candidate: File
        when (val parsed = parse(stored)) {
            null -> return null
            is Parsed.Public -> {
                if (publicRoot == null) return null
                roots = listOf(publicRoot)
                candidate = File(publicRoot, parsed.folder)
            }
            is Parsed.Absolute -> {
                roots = listOfNotNull(publicRoot) + otherRoots
                candidate = File(parsed.path)
            }
        }
        return runCatching {
            val real = candidate.canonicalFile
            val inside = roots.any { root -> real.parentFile == root.canonicalFile }
            if (inside && candidate.isDirectory && !isSymlink(candidate) && isSafeSegment(real.name)) real else null
        }.getOrNull()
    }

    /**
     * Deletes [dir] and everything in it without following symbolic links out of it. Returns true
     * when nothing is left. The caller must have validated [dir] with [legacyDeleteDir].
     */
    fun deleteTree(dir: File): Boolean {
        val children = dir.listFiles()
        if (children != null) {
            for (child in children) {
                if (child.isDirectory && !isSymlink(child)) deleteTree(child) else child.delete()
            }
        }
        return dir.delete() || !dir.exists()
    }

    private fun isSymlink(file: File): Boolean {
        val parent = file.absoluteFile.parentFile ?: return false
        val real = File(parent.canonicalFile, file.name)
        return real.canonicalFile != real.absoluteFile
    }

    private const val HASH_CHARS = 8
}
