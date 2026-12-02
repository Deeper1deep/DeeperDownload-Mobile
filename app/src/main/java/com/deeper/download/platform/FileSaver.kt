package com.deeper.download.platform

import android.Manifest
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
import com.deeper.download.core.FileCategory
import com.deeper.download.engine.ChannelTarget
import com.deeper.download.engine.DownloadTarget
import com.deeper.download.engine.FileTarget
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Creates the file a download is written to and finishes it when the download ends.
 *
 * The download is written straight into its final place, so no second copy is made and a big file
 * never needs double the space:
 * - Android 10+: an entry in MediaStore Downloads marked "pending" (hidden from other apps until done).
 * - Android 7-9: `name.part` inside Download/Deeper, renamed in place at the end. Without the storage
 *   permission the app's own folder is used instead.
 */
class FileSaver(private val context: Context) {

    class Target(val ref: String, val displayPath: String)
    class Saved(val uri: String, val displayPath: String)

    fun create(fileName: String, mime: String?, category: FileCategory, perTypeFolder: Boolean): Target {
        val sub = if (perTypeFolder) "Deeper/${category.folderName}" else "Deeper"
        val mimeType = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMime(fileName)
            ?: "application/octet-stream"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) createScoped(fileName, mimeType, sub) else createLegacy(fileName, sub)
    }

    /** Opens an existing target without cutting what is already written. */
    fun open(ref: String): DownloadTarget {
        if (isContent(ref)) {
            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(ref), "rw")
                ?: throw IOException("Cannot open the file")
            val stream = FileOutputStream(pfd.fileDescriptor)
            return ChannelTarget(stream.channel) {
                runCatching { stream.close() }
                runCatching { pfd.close() }
            }
        }
        return FileTarget.open(File(ref))
    }

    /** Size of the target as it is now, or -1 when it is gone. */
    fun length(ref: String): Long = try {
        if (isContent(ref)) {
            context.contentResolver.openFileDescriptor(Uri.parse(ref), "r")?.use { it.statSize } ?: -1
        } else {
            File(ref).takeIf { it.exists() }?.length() ?: -1
        }
    } catch (e: Exception) {
        -1
    }

    /** Makes a finished download visible to the user and to other apps. */
    fun finish(ref: String, fileName: String, mime: String?): Saved {
        val mimeType = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMime(fileName)
            ?: "application/octet-stream"
        if (isContent(ref)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Unsupported file reference")
            return finishScoped(ref, fileName)
        }
        val part = File(ref)
        val finalFile = File(part.parentFile, part.name.removeSuffix(PART_SUFFIX))
        if (part != finalFile) {
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) throw IOException("Cannot rename ${part.name}")
        }
        MediaScannerConnection.scanFile(context, arrayOf(finalFile.path), arrayOf(mimeType), null)
        return Saved(finalFile.absolutePath, shownPath(finalFile))
    }

    fun delete(ref: String): Boolean = try {
        if (isContent(ref)) {
            context.contentResolver.delete(Uri.parse(ref), null, null) > 0
        } else {
            File(ref).delete()
        }
    } catch (e: Exception) {
        false
    }

    fun exists(saved: String): Boolean = try {
        if (saved.startsWith("content://")) {
            context.contentResolver.query(Uri.parse(saved), arrayOf("_id"), null, null, null)?.use { it.count > 0 } ?: false
        } else {
            File(saved).exists()
        }
    } catch (e: Exception) {
        false
    }

    // ---- Android 10+ ----

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createScoped(fileName: String, mime: String, sub: String): Target {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$sub")
            put(MediaStore.Downloads.IS_PENDING, 1)
            // Pending entries are cleaned up after a week unless they say otherwise.
            put(MediaStore.MediaColumns.DATE_EXPIRES, System.currentTimeMillis() / 1000 + PENDING_KEEP_SECONDS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore refused the new file")
        return Target(uri.toString(), "${Environment.DIRECTORY_DOWNLOADS}/$sub/${queryName(uri) ?: fileName}")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun finishScoped(ref: String, fileName: String): Saved {
        val uri = Uri.parse(ref)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
            putNull(MediaStore.MediaColumns.DATE_EXPIRES)
        }
        if (context.contentResolver.update(uri, values, null, null) < 1) throw IOException("The file is no longer there")
        val folder = queryRelativePath(uri)?.trimEnd('/') ?: Environment.DIRECTORY_DOWNLOADS
        return Saved(ref, "$folder/${queryName(uri) ?: fileName}")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryName(uri: Uri): String? = queryString(uri, MediaStore.Downloads.DISPLAY_NAME)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryRelativePath(uri: Uri): String? = queryString(uri, MediaStore.Downloads.RELATIVE_PATH)

    private fun queryString(uri: Uri, column: String): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    // ---- Android 7-9 ----

    private fun createLegacy(fileName: String, sub: String): Target {
        val allowed = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION")
        val base = if (allowed) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        }
        val dir = File(base, sub)
        dir.mkdirs()
        if (!dir.isDirectory) throw IOException("Cannot create ${dir.path}")
        val finalFile = uniqueFile(dir, fileName)
        val part = File(dir, finalFile.name + PART_SUFFIX)
        part.createNewFile()
        return Target(part.absolutePath, shownPath(finalFile))
    }

    private fun shownPath(file: File): String {
        val publicDir = runCatching {
            @Suppress("DEPRECATION")
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        }.getOrNull()
        return if (publicDir != null && file.absolutePath.startsWith(publicDir)) {
            Environment.DIRECTORY_DOWNLOADS + file.absolutePath.removePrefix(publicDir)
        } else {
            file.path
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        fun taken(f: File) = f.exists() || File(f.path + PART_SUFFIX).exists()
        var file = File(dir, name)
        if (!taken(file)) return file
        val dot = name.lastIndexOf('.').takeIf { it > 0 }
        val stem = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        var n = 1
        while (taken(file)) {
            file = File(dir, "$stem ($n)$ext")
            n++
        }
        return file
    }

    private fun isContent(ref: String) = ref.startsWith("content://")

    companion object {
        const val PART_SUFFIX = ".part"
        private const val PENDING_KEEP_SECONDS = 365L * 24 * 3600

        fun guessMime(fileName: String): String? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return null
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }
}
