package com.deeper.download.platform

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.deeper.download.core.FileCategory
import com.deeper.download.core.PendingSweep
import com.deeper.download.core.uniqueFileName
import com.deeper.download.core.SAVE_FOLDER_REASON_FAILED
import com.deeper.download.core.SaveFolderPlan
import com.deeper.download.core.saveFolderPlan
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
    /** [fileName] is set only when the file had to get another name than the one asked for. */
    class Saved(val uri: String, val displayPath: String, val fileName: String? = null)

    /** Why the most recent [create] fell back to the app folder, or null when it did not. */
    @Volatile
    private var fallbackReason: String? = null

    /** Returns the recorded fallback reason of the last [create] and clears it. */
    fun consumeFallbackReason(): String? {
        val reason = fallbackReason
        fallbackReason = null
        return reason
    }

    fun create(fileName: String, mime: String?, category: FileCategory, perTypeFolder: Boolean, saveFolderUri: String = ""): Target {
        val sub = if (perTypeFolder) "Deeper/${category.folderName}" else "Deeper"
        val mimeType = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMime(fileName)
            ?: "application/octet-stream"
        val plan = saveFolderPlan(
            storedUri = saveFolderUri,
            hasWritePermission = hasWritePermission(saveFolderUri),
            folderExists = folderExists(saveFolderUri),
        )
        return when (plan) {
            is SaveFolderPlan.ChosenFolder -> try {
                createInTree(plan.uri, fileName, mimeType, if (perTypeFolder) category.folderName else null)
            } catch (e: Exception) {
                fallbackReason = SAVE_FOLDER_REASON_FAILED
                createInAppFolder(fileName, sub)
            }
            is SaveFolderPlan.FallbackToAppFolder -> {
                fallbackReason = plan.reason
                createInAppFolder(fileName, sub)
            }
            SaveFolderPlan.DefaultFolder ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) createScoped(fileName, mimeType, sub) else createLegacy(fileName, sub)
        }
    }

    /** Opens an existing target without cutting what is already written. */
    fun open(ref: String): DownloadTarget {
        if (isContent(ref)) {
            val pfd = try {
                context.contentResolver.openFileDescriptor(Uri.parse(ref), "rw")
            } catch (e: SecurityException) {
                // The folder permission was revoked while the download was paused or running.
                throw IOException("No access to the file any more", e)
            } catch (e: IllegalArgumentException) {
                throw IOException("The file is no longer there", e)
            } ?: throw IOException("Cannot open the file")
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

    /**
     * Usable bytes on the volume downloads are written to, or -1 when it
     * cannot be known (D26 preflight, finalised in P3): the primary
     * shared-storage volume is measured directly; a user-chosen (SAF)
     * folder sits on a volume this API cannot measure, so it returns -1
     * and the caller skips the check rather than blocking the download.
     * Best-effort only, as before.
     */
    @Suppress("DEPRECATION")
    fun freeSpaceBytes(saveFolderUri: String = ""): Long {
        if (saveFolderUri.isNotBlank()) return -1
        return runCatching {
            val dir = Environment.getExternalStorageDirectory()
                ?: context.getExternalFilesDir(null)
                ?: context.filesDir
            dir.usableSpace
        }.getOrDefault(-1)
    }

    /**
     * The name [fileName] would actually get in its destination (D30):
     * the existing names in that destination are listed (MediaStore
     * query, SAF child listing, or directory listing, per backend) and
     * ` (1)`, ` (2)`, … is applied when the name is already taken there.
     * Any backend that cannot list its destination returns [fileName]
     * unchanged — the check is best-effort and never blocks a download.
     * Callers must apply the returned name to the item before creating
     * the target, so the stored name and the file on disk agree.
     */
    fun effectiveName(
        fileName: String,
        category: FileCategory,
        perTypeFolder: Boolean,
        saveFolderUri: String = "",
    ): String {
        val sub = if (perTypeFolder) "Deeper/${category.folderName}" else "Deeper"
        val plan = saveFolderPlan(
            storedUri = saveFolderUri,
            hasWritePermission = hasWritePermission(saveFolderUri),
            folderExists = folderExists(saveFolderUri),
        )
        val existing: Set<String> = when (plan) {
            is SaveFolderPlan.ChosenFolder ->
                safChildNames(plan.uri, if (perTypeFolder) category.folderName else null)
            is SaveFolderPlan.FallbackToAppFolder -> appFolderNames(sub)
            SaveFolderPlan.DefaultFolder ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) mediaStoreNames(sub) else legacyFolderNames(sub)
        }
        if (existing.isEmpty()) return fileName
        return uniqueFileName(fileName, existing, ignoreCase = true)
    }

    /**
     * Renames a download target that is still being written (D29): the
     * pending MediaStore entry's display name, the SAF document, or the
     * plain `.part` file. Returns the (possibly new) target reference
     * the engine must store. Throws [IOException] when the rename is
     * refused; callers keep the old name in that case.
     */
    fun renameTarget(ref: String, newName: String): String {
        if (isContent(ref)) {
            val uri = Uri.parse(ref)
            if (uri.authority == MEDIA_AUTHORITY) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
                if (context.contentResolver.update(uri, values, null, null) < 1) {
                    throw IOException("Cannot rename the target")
                }
                return ref
            }
            val newUri = DocumentsContract.renameDocument(context.contentResolver, uri, newName)
                ?: throw IOException("Cannot rename the target")
            return newUri.toString()
        }
        val part = File(ref)
        if (!part.exists()) throw IOException("Target file is gone")
        val targetName = if (part.name.endsWith(PART_SUFFIX)) newName + PART_SUFFIX else newName
        val to = File(part.parentFile, targetName)
        if (to != part && to.exists()) throw IOException("A file with this name already exists")
        if (to != part && !part.renameTo(to)) throw IOException("Cannot rename the target")
        return to.absolutePath
    }

    /**
     * Deletes stale pending MediaStore entries (D32): entries still
     * marked pending whose expiry has passed and which no live download
     * is writing to. Entries the system already expired are left to it;
     * anything that cannot be queried is left alone. Best-effort only.
     */
    fun deleteStalePendingEntries(keepRefs: Set<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val nowSeconds = System.currentTimeMillis() / 1000
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DATE_EXPIRES,
            )
            val stale = ArrayList<Uri>()
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Downloads.IS_PENDING}=1",
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val expCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_EXPIRES)
                while (cursor.moveToNext()) {
                    val expires = if (cursor.isNull(expCol)) null else cursor.getLong(expCol)
                    if (expires != null && expires <= nowSeconds) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            cursor.getLong(idCol),
                        )
                        if (uri.toString() !in keepRefs) stale += uri
                    }
                }
            }
            stale.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
        }
    }

    /**
     * Deletes orphaned `.part` files (D32): half-written plain files in
     * the app's own download folders whose finished name belongs to no
     * live download and whose path no live download is writing to.
     * MediaStore/SAF orphans are covered by [deleteStalePendingEntries];
     * a user-chosen SAF folder cannot be enumerated here without its
     * settings, so it is skipped. Best-effort only.
     */
    fun deleteOrphanedParts(keepFileNames: Set<String>, keepRefs: Set<String>) {
        runCatching {
            val roots = listOfNotNull(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                context.filesDir,
            )
            for (root in roots) {
                val deeper = File(root, "Deeper")
                if (!deeper.isDirectory) continue
                deeper.walkTopDown().maxDepth(3).forEach { file ->
                    if (!file.isFile || !file.name.endsWith(PART_SUFFIX)) return@forEach
                    val baseName = file.name.removeSuffix(PART_SUFFIX)
                    if (baseName !in keepFileNames && file.absolutePath !in keepRefs) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    /** Makes a finished download visible to the user and to other apps. */
    fun finish(ref: String, fileName: String, mime: String?): Saved {
        val mimeType = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMime(fileName)
            ?: "application/octet-stream"
        if (isContent(ref)) {
            if (Uri.parse(ref).authority != MEDIA_AUTHORITY) {
                // A file in a user-chosen folder is visible from the start; nothing to publish.
                return Saved(ref, docDisplayName(ref) ?: fileName)
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Unsupported file reference")
            return finishScoped(ref, fileName)
        }
        val part = File(ref)
        val wanted = File(part.parentFile, part.name.removeSuffix(PART_SUFFIX))
        var finalFile = wanted
        if (part != wanted) {
            // A file with this name may have appeared since the download started: it is the user's, keep it.
            if (wanted.exists()) {
                val taken = part.parentFile?.list()?.toSet().orEmpty()
                finalFile = File(part.parentFile, uniqueFileName(wanted.name, taken, ignoreCase = true))
            }
            if (!part.renameTo(finalFile)) throw IOException("Cannot rename ${part.name}")
        }
        MediaScannerConnection.scanFile(context, arrayOf(finalFile.path), arrayOf(mimeType), null)
        return Saved(finalFile.absolutePath, shownPath(finalFile), finalFile.name.takeIf { finalFile != wanted })
    }

    /**
     * Renames a finished file in place and returns its new reference. Works for
     * MediaStore entries, documents in a user-chosen folder and plain files.
     * Throws [IOException] with a plain reason when the file is gone or the
     * rename is refused.
     */
    fun rename(saved: String, newName: String): Saved {
        if (isContent(saved)) {
            val uri = Uri.parse(saved)
            if (!exists(saved)) throw IOException("The file is no longer there")
            if (uri.authority == MEDIA_AUTHORITY) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
                if (context.contentResolver.update(uri, values, null, null) < 1) throw IOException("Cannot rename the file")
                val folder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    queryRelativePath(uri)?.trimEnd('/') ?: Environment.DIRECTORY_DOWNLOADS
                } else {
                    Environment.DIRECTORY_DOWNLOADS
                }
                return Saved(saved, "$folder/$newName")
            }
            val newUri = DocumentsContract.renameDocument(context.contentResolver, uri, newName)
                ?: throw IOException("Cannot rename the file")
            return Saved(newUri.toString(), newName)
        }
        val from = File(saved)
        if (!from.exists()) throw IOException("The file is no longer there")
        val to = File(from.parentFile, newName)
        // renameTo silently replaces an existing file on Android; refuse instead.
        if (to != from && to.exists() && !to.name.equals(from.name, ignoreCase = true)) throw IOException("A file with this name already exists")
        if (to != from && !from.renameTo(to)) throw IOException("Cannot rename the file")
        return Saved(to.absolutePath, shownPath(to))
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
            // The system deletes a pending entry after this time, so an abandoned half-written file
            // cannot stay forever. A download left paused longer simply starts again.
            put(MediaStore.MediaColumns.DATE_EXPIRES, System.currentTimeMillis() / 1000 + PendingSweep.PENDING_KEEP_SECONDS)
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

    /**
     * Deletes half-written Downloads entries of this app that no download refers to any more (a
     * download removed while it ran, or an app killed before it could clean up). Only entries that
     * are still pending, older than an hour and outside the torrent export folder are touched.
     * [liveRefs] are the targets of the downloads that still exist. Blocking; returns how many were removed.
     */
    fun sweepAbandonedPending(liveRefs: Collection<String>): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return runCatching { sweepScoped(liveRefs.mapNotNull(PendingSweep::idOf).toSet()) }.getOrDefault(0)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun sweepScoped(liveIds: Set<Long>): Int {
        val resolver = context.contentResolver
        val base = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DATE_ADDED,
            MediaStore.Downloads.IS_PENDING,
            MediaStore.Downloads.RELATIVE_PATH,
        )
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val args = android.os.Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
            }
            resolver.query(base, columns, args, null)
        } else {
            @Suppress("DEPRECATION")
            resolver.query(MediaStore.setIncludePending(base), columns, null, null, null)
        }
        val rows = ArrayList<PendingSweep.Row>()
        val exportPrefix = "${Environment.DIRECTORY_DOWNLOADS}/${com.deeper.download.torrent.ExportLocation.ROOT}/"
        cursor?.use { c ->
            while (c.moveToNext()) {
                // Whatever the query returned, only entries that really are pending are candidates.
                if (c.getInt(2) != 1) continue
                if (c.getString(3)?.startsWith(exportPrefix) == true) continue
                rows += PendingSweep.Row(c.getLong(0), c.getLong(1))
            }
        }
        val ids = PendingSweep.abandoned(rows, liveIds, System.currentTimeMillis() / 1000)
        ids.forEach { resolver.delete(ContentUris.withAppendedId(base, it), null, null) }
        return ids.size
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

    // ---- User-chosen folder (SAF) ----

    /** The stored folder's write permission, still held. Blank choices count as fine. */
    private fun hasWritePermission(uriString: String): Boolean {
        if (uriString.isBlank()) return true
        return try {
            context.contentResolver.persistedUriPermissions.any { it.uri.toString() == uriString && it.isWritePermission }
        } catch (e: Exception) {
            false
        }
    }

    /** Whether the stored folder still exists. Blank choices count as fine. */
    private fun folderExists(uriString: String): Boolean {
        if (uriString.isBlank()) return true
        return try {
            val treeUri = Uri.parse(uriString)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            context.contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }

    private fun createInTree(treeUriString: String, fileName: String, mime: String, subFolder: String?): Target {
        val resolver = context.contentResolver
        val treeUri = Uri.parse(treeUriString)
        var parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        if (subFolder != null) parent = findOrCreateFolder(treeUri, parent, subFolder)
        val docUri = DocumentsContract.createDocument(resolver, parent, mime, fileName)
            ?: throw IOException("The chosen folder refused the new file")
        val name = docDisplayName(docUri.toString()) ?: fileName
        return Target(docUri.toString(), if (subFolder != null) "$subFolder/$name" else name)
    }

    private fun findOrCreateFolder(treeUri: Uri, parent: Uri, name: String): Uri {
        val resolver = context.contentResolver
        val parentId = DocumentsContract.getDocumentId(parent)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        resolver.query(childrenUri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == name && cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        return DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: throw IOException("Cannot create the $name folder")
    }

    private fun docDisplayName(ref: String): String? = runCatching {
        context.contentResolver.query(
            Uri.parse(ref),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** The fallback for a broken chosen folder: the app's own downloads folder, plain files. */
    private fun createInAppFolder(fileName: String, sub: String): Target {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dir = File(base, sub)
        dir.mkdirs()
        if (!dir.isDirectory) throw IOException("Cannot create ${dir.path}")
        val finalFile = uniqueFile(dir, fileName)
        val part = File(dir, finalFile.name + PART_SUFFIX)
        part.createNewFile()
        return Target(part.absolutePath, shownPath(finalFile))
    }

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

    // ---- Destination name listings (D30) ----

    /** Display names already present in a MediaStore Downloads subfolder, or empty when the query fails. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreNames(sub: String): Set<String> = runCatching {
        val path = "${Environment.DIRECTORY_DOWNLOADS}/$sub"
        val names = HashSet<String>()
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH}=? OR ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(path, "$path/"),
            null,
        )?.use { cursor ->
            val col = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                cursor.getString(col)?.takeIf { it.isNotEmpty() }?.let { names += it }
            }
        }
        names.toSet()
    }.getOrDefault(emptySet())

    /** Display names of the children of a user-chosen (SAF) folder, or empty when it cannot be listed. */
    private fun safChildNames(treeUriString: String, subFolder: String?): Set<String> = runCatching {
        val resolver = context.contentResolver
        val treeUri = Uri.parse(treeUriString)
        var parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        if (subFolder != null) {
            parent = findFolderOnly(treeUri, parent, subFolder) ?: return@runCatching emptySet<String>()
        }
        val parentId = DocumentsContract.getDocumentId(parent)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val names = HashSet<String>()
        resolver.query(childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getString(0)?.takeIf { it.isNotEmpty() }?.let { names += it }
            }
        }
        names.toSet()
    }.getOrDefault(emptySet())

    /** The child folder of [parent] named [name], without creating it (unlike [findOrCreateFolder]). */
    private fun findFolderOnly(treeUri: Uri, parent: Uri, name: String): Uri? = runCatching {
        val parentId = DocumentsContract.getDocumentId(parent)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == name && cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return@runCatching DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        null
    }.getOrNull()

    /** Names in the app's own download folder, including `.part` files counted under their finished name. */
    private fun appFolderNames(sub: String): Set<String> {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return plainFolderNames(File(base, sub))
    }

    /** Names in the legacy (Android 7–9) download folder, including `.part` files counted under their finished name. */
    private fun legacyFolderNames(sub: String): Set<String> {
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
        return plainFolderNames(File(base, sub))
    }

    private fun plainFolderNames(dir: File): Set<String> {
        if (!dir.isDirectory) return emptySet()
        val names = HashSet<String>()
        dir.listFiles()?.forEach { file ->
            names += file.name
            if (file.name.endsWith(PART_SUFFIX)) names += file.name.removeSuffix(PART_SUFFIX)
        }
        return names
    }

    private fun isContent(ref: String) = ref.startsWith("content://")

    companion object {
        const val PART_SUFFIX = ".part"
        private const val MEDIA_AUTHORITY = "media"

        fun guessMime(fileName: String): String? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return null
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }
}
