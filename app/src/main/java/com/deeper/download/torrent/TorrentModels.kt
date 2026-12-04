package com.deeper.download.torrent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TorrentState { DOWNLOADING, PAUSED, SEEDING, QUEUED, CHECKING, FINISHED, ERROR }

data class TorrentFileEntry(val path: String, val size: Long, val selected: Boolean = true)

/**
 * One torrent task. The live numbers (speeds, peers, progress) stay at their "unknown" values until a
 * transfer engine exists; this build stores the torrent's information but does not transfer data.
 */
data class TorrentItem(
    val id: Long,
    val infoHash: String,
    val name: String,
    /** -1 when only a magnet link is known. */
    val totalBytes: Long,
    val files: List<TorrentFileEntry>,
    val trackers: List<String>,
    val pieceLength: Long,
    val pieceCount: Int,
    val magnet: String?,
    val createdAt: Long,
    val state: TorrentState = TorrentState.QUEUED,
    val downloadedBytes: Long = 0,
    val downSpeedBps: Long = 0,
    val upSpeedBps: Long = 0,
    /** -1 when unknown. */
    val seeders: Int = -1,
    val leechers: Int = -1,
    val etaSeconds: Long = -1,
) {
    val progress: Float get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val isDone: Boolean get() = state == TorrentState.FINISHED || state == TorrentState.SEEDING
    val selectedBytes: Long get() = files.filter { it.selected }.sumOf { it.size }
}

sealed interface TorrentAddResult {
    data class Added(val id: Long) : TorrentAddResult
    data object Duplicate : TorrentAddResult
}

interface TorrentEngine {
    /** False in this build: no component that exchanges data with peers is included yet. */
    val available: Boolean
}

object NoTorrentEngine : TorrentEngine {
    override val available = false
}

/** Keeps the torrent list on disk. Nothing here talks to the network. */
class TorrentRepository(private val file: File, val engine: TorrentEngine = NoTorrentEngine) {
    private val state = MutableStateFlow(load())
    val items: StateFlow<List<TorrentItem>> = state.asStateFlow()

    fun get(id: Long): TorrentItem? = state.value.firstOrNull { it.id == id }

    fun add(meta: TorrentMeta, magnet: String?): TorrentAddResult {
        if (state.value.any { it.infoHash == meta.infoHash }) return TorrentAddResult.Duplicate
        val id = (state.value.maxOfOrNull { it.id } ?: 0L) + 1
        val item = TorrentItem(
            id = id,
            infoHash = meta.infoHash,
            name = meta.name,
            totalBytes = meta.totalBytes,
            files = meta.files.map { TorrentFileEntry(it.path, it.size) },
            trackers = meta.trackers,
            pieceLength = meta.pieceLength,
            pieceCount = meta.pieceCount,
            magnet = magnet,
            createdAt = System.currentTimeMillis(),
        )
        commit(state.value + item)
        return TorrentAddResult.Added(id)
    }

    /** Removes the tasks. With no engine nothing was ever downloaded, so there are no files to delete. */
    fun remove(ids: Set<Long>) = commit(state.value.filterNot { it.id in ids })

    fun setFileSelected(id: Long, index: Int, selected: Boolean) {
        commit(
            state.value.map { item ->
                if (item.id != id || index !in item.files.indices) item
                else item.copy(files = item.files.mapIndexed { i, f -> if (i == index) f.copy(selected = selected) else f })
            },
        )
    }

    private fun commit(next: List<TorrentItem>) {
        state.value = next
        runCatching {
            val arr = JSONArray()
            next.forEach { arr.put(toJson(it)) }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun load(): List<TorrentItem> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { i -> runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun toJson(t: TorrentItem) = JSONObject().apply {
        put("id", t.id); put("hash", t.infoHash); put("name", t.name); put("total", t.totalBytes)
        put("files", JSONArray().apply {
            t.files.forEach { put(JSONObject().put("p", it.path).put("s", it.size).put("sel", it.selected)) }
        })
        put("trackers", JSONArray(t.trackers))
        put("pl", t.pieceLength); put("pc", t.pieceCount)
        put("magnet", t.magnet ?: JSONObject.NULL)
        put("created", t.createdAt); put("state", t.state.name)
    }

    private fun fromJson(o: JSONObject): TorrentItem {
        val files = o.getJSONArray("files").let { a ->
            (0 until a.length()).map { val f = a.getJSONObject(it); TorrentFileEntry(f.getString("p"), f.getLong("s"), f.optBoolean("sel", true)) }
        }
        val trackers = o.getJSONArray("trackers").let { a -> (0 until a.length()).map { a.getString(it) } }
        return TorrentItem(
            id = o.getLong("id"), infoHash = o.getString("hash"), name = o.getString("name"), totalBytes = o.getLong("total"),
            files = files, trackers = trackers, pieceLength = o.optLong("pl"), pieceCount = o.optInt("pc"),
            magnet = if (o.isNull("magnet")) null else o.getString("magnet"),
            createdAt = o.getLong("created"),
            state = runCatching { TorrentState.valueOf(o.getString("state")) }.getOrDefault(TorrentState.QUEUED),
        )
    }
}
