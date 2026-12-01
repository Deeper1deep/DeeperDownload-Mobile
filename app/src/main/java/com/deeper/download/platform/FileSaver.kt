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
import java.io.File
import java.io.IOException

/**
 * Moves a finished file from the app's working folder into the public Download/Deeper folder.
 * Android 10+ uses MediaStore (no permission needed). Older versions write to the folder directly
 * and fall back to the app's own folder when the storage permission was refused.
 */
class FileSaver(private val context: Context) {

    class Saved(val uri: String, val displayPath: String)

    fun save(part: File, fileName: String, mime: String?, category: FileCategory, perTypeFolder: Boolean): Saved {
        val sub = if (perTypeFolder) "Deeper/${category.folderName}" else "Deeper"
        val mimeType = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMime(fileName)
            ?: "application/octet-stream"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveScoped(part, fileName, mimeType, sub)
        } else {
            saveLegacy(part, fileName, mimeType, sub)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveScoped(part: File, fileName: String, mime: String, sub: String): Saved {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$sub")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore refused the new file")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open the new file")
            out.use { sink -> part.inputStream().use { it.copyTo(sink, 256 * 1024) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw if (e is IOException) e else IOException(e)
        }
        val name = queryName(uri) ?: fileName
        return Saved(uri.toString(), "${Environment.DIRECTORY_DOWNLOADS}/$sub/$name")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun saveLegacy(part: File, fileName: String, mime: String, sub: String): Saved {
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
        val target = uniqueFile(dir, fileName)
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = false)
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
        val shown = if (allowed) "${Environment.DIRECTORY_DOWNLOADS}/$sub/${target.name}" else target.path
        return Saved(target.absolutePath, shown)
    }

    fun delete(saved: String): Boolean = try {
        if (saved.startsWith("content://")) {
            context.contentResolver.delete(Uri.parse(saved), null, null) > 0
        } else {
            File(saved).delete()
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

    private fun uniqueFile(dir: File, name: String): File {
        var file = File(dir, name)
        if (!file.exists()) return file
        val dot = name.lastIndexOf('.').takeIf { it > 0 }
        val stem = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        var n = 1
        while (file.exists()) {
            file = File(dir, "$stem ($n)$ext")
            n++
        }
        return file
    }

    companion object {
        fun guessMime(fileName: String): String? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return null
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }
}
