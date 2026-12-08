package com.deeper.download.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.core.isValidMagnetLink
import com.deeper.download.core.wifiHoldApplies
import com.deeper.download.deeperApp
import com.deeper.download.torrent.AddResult
import com.deeper.download.torrent.TorrentItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** What the UI should tell the user after an add attempt. */
enum class TorrentAddOutcome { ADDED, DUPLICATE, INVALID, WIFI_BLOCKED }

/**
 * The torrent list's view model: a thin adapter over the app's torrent
 * engine (through [TorrentGateway]). The engine itself enforces the
 * Wi-Fi-only setting on every transfer; here adds are also refused with
 * a clear message while it holds.
 */
class TorrentViewModel(app: Application) : AndroidViewModel(app) {

    private val gateway: TorrentGateway = EngineTorrentGateway(app, app.deeperApp.torrentEngine)
    private val settings = app.deeperApp.settings

    val items: StateFlow<List<TorrentItem>> = gateway.items
    val startError: StateFlow<String?> = gateway.startError

    private val _wifiBlocked = MutableStateFlow(false)

    /** True while the Wi-Fi-only setting holds transfers back on the current network. */
    val wifiBlocked: StateFlow<Boolean> = _wifiBlocked.asStateFlow()

    init {
        val network = app.deeperApp.network
        viewModelScope.launch {
            combine(network.linkState, settings.settings) { link, current ->
                wifiHoldApplies(current.wifiOnly, link.onWifi, link.metered)
            }.collect { _wifiBlocked.value = it }
        }
    }

    /** Adds a magnet link after the pure validation; the engine stays the final judge. */
    suspend fun addMagnet(raw: String): TorrentAddOutcome {
        if (!isValidMagnetLink(raw)) return TorrentAddOutcome.INVALID
        if (_wifiBlocked.value) return TorrentAddOutcome.WIFI_BLOCKED
        return when (gateway.addMagnet(raw.trim())) {
            is AddResult.Added -> TorrentAddOutcome.ADDED
            is AddResult.Duplicate -> TorrentAddOutcome.DUPLICATE
            is AddResult.Invalid -> TorrentAddOutcome.INVALID
        }
    }

    /** Adds a `.torrent` file's bytes (read by the picker in the sheet). */
    suspend fun addTorrentFile(bytes: ByteArray): TorrentAddOutcome {
        if (_wifiBlocked.value) return TorrentAddOutcome.WIFI_BLOCKED
        return when (gateway.addTorrentFile(bytes)) {
            is AddResult.Added -> TorrentAddOutcome.ADDED
            is AddResult.Duplicate -> TorrentAddOutcome.DUPLICATE
            is AddResult.Invalid -> TorrentAddOutcome.INVALID
        }
    }

    fun pause(infoHash: String) = gateway.pause(infoHash)
    fun resume(infoHash: String) = gateway.resume(infoHash)
    fun remove(infoHash: String, deleteExported: Boolean) = gateway.remove(infoHash, deleteExported)
    fun openExported(item: TorrentItem): Boolean = gateway.openExported(item.record)
}
