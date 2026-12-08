package com.deeper.download.torrent

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream

/** The finished download cannot be copied to the public folder. The message is short and readable. */
class ExportException(message: String) : Exception(message)

/** One file to copy. [sourceRelative] is relative to the torrent's work folder. */
data class ExportItem(
    val sourceRelative: String,
    /** Folders below the torrent's export folder, joined with '/'. Empty when the file is directly inside it. */
    val subDir: String,
    val fileName: String,
    val size: Long,
)


/** What is copied where. [folder] is the folder below `Download/Deeper/Torrents/`. */
data class ExportPlan(val folder: String, val items: List<ExportItem>) {
    val totalBytes: Long get() = items.sumOf { it.size }
}

/** Pure part of the export: decides names and paths. No Android and no disk, so it is unit-tested. */
object TorrentExportPlan {
    /** Below the public Download folder. */
    const val ROOT = ExportLocation.ROOT

    /**
     * The folder a torrent is exported into. A multi-file torrent uses its own name. A single-file
     * torrent uses the name without its extension, so the result is `Torrents/Movie/Movie.mkv`
     * and not `Torrents/Movie.mkv/Movie.mkv`.
     */
    fun folderName(record: TorrentRecord): String {
        val name = record.name
        if (record.isMultiFile) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot).trim() else name
        return TorrentRecord.safeTorrentName(stem, record.infoHash)
    }

    /** Throws [ExportException] when the record has no files or any path could escape its folder. */
    fun build(record: TorrentRecord): ExportPlan {
        if (record.files.isEmpty()) throw ExportException("The file list is not known")
        if (!isSafePart(record.name)) throw ExportException("The torrent name is not safe to use")
        val items = record.files.map { file ->
            val parts = file.path.split('/')
            if (parts.any { !isSafePart(it) }) throw ExportException("A file path is not safe to use")
            ExportItem(

                sourceRelative = if (record.isMultiFile) record.name + "/" + file.path else file.path,
                subDir = parts.dropLast(1).joinToString("/"),
                fileName = parts.last(),
                size = file.size,
            )
        }
        return ExportPlan(folderName(record), items)
    }

    /** The path below the public Download folder for one item, e.g. `Deeper/Torrents/Show/Season 1`. */
    fun relativeDir(folder: String, item: ExportItem): String =
        if (item.subDir.isEmpty()) "$ROOT/$folder" else "$ROOT/$folder/${item.subDir}"

    internal fun isSafePart(part: String): Boolean =
        part.isNotBlank() && part != "." && part != ".." &&
            part.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }
}

/**
 * Copies a finished torrent from its work folder to `Download/Deeper/Torrents/<name>/`.
 *
 * All-or-nothing: every file is written hidden first (a "pending" MediaStore entry on Android 10+,
 * `name.part` on Android 7-9) and only when all of them are complete are they made visible. If
 * anything fails, or the app dies halfway, the user never sees a half-exported torrent, and what
 * was written is removed again.
 *
 * Without the storage permission on Android 7-9 the app's own Download folder is used, as in
 * the direct downloads.
 */
class TorrentExporter(private val context: Context) {

    private class Created(val uri: Uri?, val part: File?, val finalFile: File?, val mime: String?)


    /**
     * Blocking: call it from a background thread. [workDir] is the folder the torrent library
     * downloaded into. [cancelled] is checked between buffers. [onBytes] receives the total number
     * of bytes copied so far. Returns the folder as it should be shown to the user.
     */
    fun export(
        workDir: File,
        record: TorrentRecord,
        cancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): String {
        val plan = TorrentExportPlan.build(record)
        val sources = plan.items.map { item ->
            val file = File(workDir, item.sourceRelative)
            if (!isInside(workDir, file)) throw ExportException("A file path is not safe to use")
            if (!file.isFile) throw ExportException("A downloaded file is missing: ${item.fileName}")
            if (file.length() < item.size) throw ExportException("A downloaded file is incomplete: ${item.fileName}")
            file
        }

        val scoped = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val legacy = if (scoped) null else legacyBase()
        // The info-hash in the name keeps two same-named torrents in separate folders on every
        // Android version; the legacy check below only guards against re-exporting the same one.
        val wanted = ExportLocation.uniqueFolderName(plan.folder, record.infoHash)
        val folder = if (legacy != null) uniqueFolder(legacy.dir, wanted) else wanted

        val created = ArrayList<Created>()
        try {
            var copied = 0L
            for ((i, item) in plan.items.withIndex()) {
                if (cancelled()) throw InterruptedIOException("Export cancelled")
                val relDir = TorrentExportPlan.relativeDir(folder, item)
                val mime = guessMime(item.fileName)

                val target = if (scoped) {
                    createScoped(item.fileName, mime, relDir)
                } else {
                    createLegacy(File(legacy!!.dir, relDir), item.fileName, mime)
                }
                created += target
                openOutput(target).use { out ->
                    copied = copy(sources[i], out, copied, cancelled, onBytes)
                }
            }
            created.forEach { finish(it) }
        } catch (e: Throwable) {
            created.forEach { runCatching { discard(it) } }
            throw e
        }

        val allowed = legacy?.publicDir ?: true
        return if (allowed) {
            "${Environment.DIRECTORY_DOWNLOADS}/${TorrentExportPlan.ROOT}/$folder"
        } else {
            File(legacy!!.dir, "${TorrentExportPlan.ROOT}/$folder").path
        }
    }

    /**
     * Deletes what [export] copied for [record], best effort. Blocking: call it from a background
     * thread. Does nothing for a torrent that was never exported.
     *
     * Only the folder recorded in [TorrentRecord.exportedPath] is touched, and only if it passes
     * the checks in [ExportLocation]. The folder name carries the torrent's info-hash, so another
     * torrent's files are never matched.
     */
    fun deleteExported(record: TorrentRecord) {
        val location = ExportLocation.parse(record.exportedPath) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && location is ExportLocation.Parsed.Public) {
            deleteScoped(location.folder)
        } else {
            val publicRoot = File(
                @Suppress("DEPRECATION") Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ExportLocation.ROOT,
            )
            val ownRoots = listOfNotNull(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                context.filesDir,
            ).map { File(it, ExportLocation.ROOT) }
            val dir = ExportLocation.legacyDeleteDir(record.exportedPath, publicRoot, ownRoots) ?: return
            ExportLocation.deleteTree(dir)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteScoped(folder: String) {
        val resolver = context.contentResolver
        val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val ids = ArrayList<Long>()
        // LIKE treats '%' and '_' as wildcards, so the name is escaped and every row is checked again.
        resolver.query(
            uri,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? ESCAPE '\\'",
            arrayOf(ExportLocation.escapeLike(ExportLocation.relativePathOf(folder)) + "%"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (ExportLocation.belongsToFolder(c.getString(1), folder)) ids += c.getLong(0)
            }
        }
        ids.forEach { resolver.delete(ContentUris.withAppendedId(uri, it), null, null) }
    }

    // ---- copying ----

    private fun copy(source: File, out: OutputStream, startAt: Long, cancelled: () -> Boolean, onBytes: (Long) -> Unit): Long {
        var total = startAt
        val buffer = ByteArray(BUFFER_SIZE)
        FileInputStream(source).use { input ->
            while (true) {
                if (cancelled()) throw InterruptedIOException("Export cancelled")

                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                total += n
                onBytes(total)
            }
        }
        out.flush()
        return total
    }

    private fun openOutput(target: Created): OutputStream =
        if (target.uri != null) {
            context.contentResolver.openOutputStream(target.uri, "w") ?: throw IOException("Cannot open the new file")
        } else {
            FileOutputStream(target.part!!)
        }

    // ---- Android 10+ ----

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createScoped(fileName: String, mime: String?, relativeDir: String): Created {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$relativeDir")
            put(MediaStore.Downloads.IS_PENDING, 1)
            // Pending entries are cleaned up after a while unless they say otherwise.
            put(MediaStore.MediaColumns.DATE_EXPIRES, System.currentTimeMillis() / 1000 + PENDING_KEEP_SECONDS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore refused the new file")

        return Created(uri, null, null, mime)
    }

    // ---- Android 7-9 ----

    private class LegacyBase(val dir: File, val publicDir: Boolean)

    private fun legacyBase(): LegacyBase {
        val allowed = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION")
        val dir = if (allowed) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        }
        return LegacyBase(dir, allowed)
    }

    /** A folder name that does not exist yet, so an earlier export is never mixed with this one. */
    private fun uniqueFolder(base: File, folder: String): String {
        fun taken(name: String) = File(base, "${TorrentExportPlan.ROOT}/$name").exists()
        if (!taken(folder)) return folder
        var n = 1
        while (taken("$folder ($n)")) n++
        return "$folder ($n)"
    }

    private fun createLegacy(dir: File, fileName: String, mime: String?): Created {
        dir.mkdirs()

        if (!dir.isDirectory) throw IOException("Cannot create ${dir.path}")
        var finalFile = File(dir, fileName)
        if (finalFile.exists() || File(finalFile.path + PART_SUFFIX).exists()) {
            val dot = fileName.lastIndexOf('.').takeIf { it > 0 }
            val stem = if (dot != null) fileName.substring(0, dot) else fileName
            val ext = if (dot != null) fileName.substring(dot) else ""
            var n = 1
            do {
                finalFile = File(dir, "$stem ($n)$ext")
                n++
            } while (finalFile.exists() || File(finalFile.path + PART_SUFFIX).exists())
        }
        val part = File(finalFile.path + PART_SUFFIX)
        part.createNewFile()
        return Created(null, part, finalFile, mime)
    }

    // ---- finishing and cleaning up ----

    private fun finish(target: Created) {
        if (target.uri != null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Unsupported file reference")
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
                putNull(MediaStore.MediaColumns.DATE_EXPIRES)
            }
            if (context.contentResolver.update(target.uri, values, null, null) < 1) throw IOException("The file is no longer there")
        } else {
            val part = target.part!!
            val finalFile = target.finalFile!!
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) throw IOException("Cannot rename ${part.name}")

            MediaScannerConnection.scanFile(context, arrayOf(finalFile.path), arrayOf(target.mime), null)
        }
    }

    /** Removes what was written, whether it is still hidden or already visible. */
    private fun discard(target: Created) {
        if (target.uri != null) {
            context.contentResolver.delete(target.uri, null, null)
        } else {
            target.part?.delete()
            target.finalFile?.delete()
        }
    }

    private fun guessMime(fileName: String): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun isInside(root: File, file: File): Boolean = try {
        val base = root.canonicalPath
        file.canonicalPath.startsWith(base + File.separator)
    } catch (e: IOException) {
        false
    }

    private companion object {
        const val PART_SUFFIX = ".part"
        const val BUFFER_SIZE = 256 * 1024
        const val PENDING_KEEP_SECONDS = 365L * 24 * 3600
    }

}
