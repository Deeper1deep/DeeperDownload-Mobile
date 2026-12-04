package com.deeper.download.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.deeper.download.deeperApp
import com.deeper.download.engine.Io
import com.deeper.download.torrent.TorrentAddResult
import com.deeper.download.torrent.TorrentItem
import com.deeper.download.torrent.TorrentMeta
import com.deeper.download.torrent.TorrentParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** What the add-torrent sheet is showing. */
sealed interface TorrentInput {
    data object Empty : TorrentInput
    data object Invalid : TorrentInput
    data object UnreadableFile : TorrentInput
    data class Ready(val meta: TorrentMeta, val magnet: String?) : TorrentInput
}

class TorrentViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.deeperApp.torrents
    val items: StateFlow<List<TorrentItem>> = repo.items
    val engineAvailable: Boolean get() = repo.engine.available

    private val _input = MutableStateFlow<TorrentInput>(TorrentInput.Empty)
    val input: StateFlow<TorrentInput> = _input.asStateFlow()

    fun item(id: Long): TorrentItem? = repo.get(id)

    fun onMagnetText(text: String) {
        _input.value = when {
            text.isBlank() -> TorrentInput.Empty
            else -> TorrentParser.parseMagnet(text)?.let { TorrentInput.Ready(it, text.trim()) } ?: TorrentInput.Invalid
        }
    }

    suspend fun onTorrentFile(uri: Uri) {
        val bytes = withContext(Io.dispatcher) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_FILE) }
            }.getOrNull()
        }
        val meta = bytes?.let { TorrentParser.parseFile(it) }
        _input.value = if (meta != null) TorrentInput.Ready(meta, null) else TorrentInput.UnreadableFile
    }

    fun reset() {
        _input.value = TorrentInput.Empty
    }

    fun addCurrent(): TorrentAddResult? {
        val ready = _input.value as? TorrentInput.Ready ?: return null
        val result = repo.add(ready.meta, ready.magnet)
        reset()
        return result
    }

    fun remove(ids: Set<Long>) = repo.remove(ids)
    fun setFileSelected(id: Long, index: Int, selected: Boolean) = repo.setFileSelected(id, index, selected)

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() <= limit) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_FILE = 8 * 1024 * 1024
    }
}
