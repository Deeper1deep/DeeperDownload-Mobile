package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.OfflineKind
import com.deeper.download.core.OfflinePage
import com.deeper.download.core.addOfflinePage
import com.deeper.download.core.droppedByAdd
import com.deeper.download.core.newOfflineId
import com.deeper.download.core.offlineFileName
import com.deeper.download.core.offlineIndexToJson
import com.deeper.download.core.parseOfflineIndex
import com.deeper.download.core.removeOfflinePage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.SecureRandom

/**
 * Pages saved for offline reading, kept in the app's private storage (`files/offline`): one file per page
 * plus a small JSON index. Nothing here is ever sent anywhere, and file names come only from generated ids.
 */
class OfflinePageStore private constructor(context: Context) {
    private val dir = File(context.filesDir, "offline").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val lock = Any()
    private val state = MutableStateFlow(load())
    val pages: StateFlow<List<OfflinePage>> = state.asStateFlow()

    /** Entries whose file is gone or empty are dropped from the list, so the list always matches the disk. */
    private fun load(): List<OfflinePage> {
        val parsed = parseOfflineIndex(runCatching { indexFile.readText() }.getOrNull())
        return parsed.mapNotNull { p ->
            val f = fileOf(p) ?: return@mapNotNull null
            if (f.isFile && f.length() > 0) p.copy(bytes = f.length()) else null
        }
    }

    /** The page's file, only when its name is a safe generated one and it really lives inside the offline folder. */
    fun fileOf(page: OfflinePage): File? {
        val name = offlineFileName(page) ?: return null
        val f = File(dir, name)
        return if (f.canonicalFile.parentFile == dir.canonicalFile) f else null
    }

    /** A new, empty target file for a page about to be saved; the caller fills it, then calls [commit]. */
    fun reserve(url: String, title: String, kind: OfflineKind): Pair<OfflinePage, File>? {
        val page = OfflinePage(newOfflineId(System.currentTimeMillis(), SecureRandom().nextLong()), url, title.ifBlank { url }, System.currentTimeMillis(), kind, 0)
        val f = fileOf(page) ?: return null
        return page to f
    }

    /** Records a saved page once its file is complete; false (and the file is removed) when the file is empty. */
    fun commit(page: OfflinePage, file: File): Boolean = synchronized(lock) {
        if (!file.isFile || file.length() <= 0) {
            file.delete()
            return false
        }
        val before = state.value
        val after = addOfflinePage(before, page.copy(bytes = file.length()))
        // A copy saved earlier of the same page and kind is replaced; its file goes with it.
        droppedByAdd(before, after).forEach { fileOf(it)?.delete() }
        write(after)
        true
    }

    fun delete(id: String) = synchronized(lock) {
        state.value.firstOrNull { it.id == id }?.let { fileOf(it)?.delete() }
        write(removeOfflinePage(state.value, id))
    }

    fun deleteAll() = synchronized(lock) {
        state.value.forEach { fileOf(it)?.delete() }
        write(emptyList())
    }

    private fun write(list: List<OfflinePage>) {
        state.value = list
        val tmp = File(dir, "index.json.tmp")
        runCatching {
            tmp.writeText(offlineIndexToJson(list))
            if (!tmp.renameTo(indexFile)) { indexFile.delete(); tmp.renameTo(indexFile) }
        }
    }

    /** Free space on the volume that holds the offline folder, in bytes. */
    fun freeBytes(): Long = runCatching { dir.usableSpace }.getOrDefault(0L)

    companion object {
        @Volatile private var instance: OfflinePageStore? = null
        fun get(context: Context): OfflinePageStore =
            instance ?: synchronized(this) { instance ?: OfflinePageStore(context.applicationContext).also { instance = it } }
    }
}
