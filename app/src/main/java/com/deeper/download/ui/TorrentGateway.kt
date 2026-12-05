package com.deeper.download.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.deeper.download.torrent.AddResult
import com.deeper.download.torrent.TorrentEngine
import com.deeper.download.torrent.TorrentExportPlan
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentRecord
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * The small interface the torrent UI talks to. It wraps the engine's
 * public API and adds the two things the engine deliberately does not
 * do: deleting the exported copy of a finished torrent, and opening an
 * exported file. (A `remove(infoHash, deleteFiles)` flag on the engine
 * itself would make the first of these unnecessary — see the PR notes.)
 */
interface TorrentGateway {
    val items: StateFlow<List<TorrentItem>>
    val startError: StateFlow<String?>

    suspend fun addMagnet(magnet: String): AddResult
    suspend fun addTorrentFile(bytes: ByteArray): AddResult
    fun pause(infoHash: String)
    fun resume(infoHash: String)

    /**
     * Removes a torrent. The engine always deletes its private work
     * files; [deleteExported] additionally deletes the exported folder
     * of a completed torrent, best effort.
     */
    fun remove(infoHash: String, deleteExported: Boolean)

    /** Opens the first exported file of a completed torrent. False when it cannot be found or opened. */
    fun openExported(record: TorrentRecord): Boolean
}

/** The gateway backed by the app's single [TorrentEngine]. */
class EngineTorrentGateway(
    private val app: Application,
    private val engine: TorrentEngine,
) : TorrentGateway {

    override val items: StateFlow<List<TorrentItem>> get() = engine.items
    override val startError: StateFlow<String?> get() = engine.startError

    override suspend fun addMagnet(magnet: String): AddResult = engine.addMagnet(magnet)

    override suspend fun addTorrentFile(bytes: ByteArray): AddResult = engine.addTorrentFile(bytes)

    override fun pause(infoHash: String) = engine.pause(infoHash)

    override fun resume(infoHash: String) = engine.resume(infoHash)

    override fun remove(infoHash: String, deleteExported: Boolean) {
        val record = engine.items.value.firstOrNull { it.record.infoHash == infoHash }?.record
        engine.remove(infoHash)
        if (deleteExported && record?.exportedPath != null) {
            runCatching { deleteExportedFolder(record) }
        }
    }

    override fun openExported(record: TorrentRecord): Boolean {
        val exported = record.exportedPath ?: return false
        return runCatching {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                firstExportedUri(record) ?: return false
            } else {
                val folder = File(exported)
                val first = folder.listFiles()?.firstOrNull { it.isFile } ?: return false
                FileProvider.getUriForFile(app, "${app.packageName}.files", first)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, app.contentResolver.getType(uri) ?: "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            app.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** The MediaStore URI of the first file inside the torrent's exported folder (Android 10+). */
    private fun firstExportedUri(record: TorrentRecord): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val relative = "Download/${TorrentExportPlan.ROOT}/${TorrentExportPlan.folderName(record)}/"
        val projection = arrayOf(MediaStore.Downloads._ID)
        app.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Downloads.RELATIVE_PATH} = ?",
            arrayOf(relative),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
            }
        }
        return null
    }

    /** Deletes every exported file of [record] (MediaStore on Android 10+, the folder itself below). */
    private fun deleteExportedFolder(record: TorrentRecord) {
        val exported = record.exportedPath ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relative = "Download/${TorrentExportPlan.ROOT}/${TorrentExportPlan.folderName(record)}/"
            app.contentResolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(relative),
            )
            // Files in subfolders carry their own relative path; delete those too.
            app.contentResolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf("$relative%"),
            )
        } else if (exported.startsWith("/")) {
            File(exported).deleteRecursively()
        }
    }
}
