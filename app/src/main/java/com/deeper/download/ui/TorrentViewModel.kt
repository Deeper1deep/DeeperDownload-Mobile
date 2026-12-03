package com.deeper.download.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deeper.download.core.isValidMagnetLink
import com.deeper.download.deeperApp
import com.deeper.download.torrent.AddResult
import com.deeper.download.torrent.TorrentItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the UI should tell the user after an add attempt. */
enum class TorrentAddOutcome { ADDED, DUPLICATE, INVALID, WIFI_BLOCKED }

/**
 * The torrent list's view model: a thin adapter over the app's torrent
 * engine (through [TorrentGateway]). The Wi-Fi-only setting is enforced
 * here at the UI level — adds are refused with a clear message while it
 * is on and the device is not on Wi-Fi; engine-level enforcement is the
 * reviewer's follow-up, as agreed.
 */
class TorrentViewModel(app: Application) : AndroidViewModel(app) {

    private val gateway: TorrentGateway = EngineTorrentGateway(app, app.deeperApp.torrentEngine)
    private val settings = app.deeperApp.settings

    val items: StateFlow<List<TorrentItem>> = gateway.items
    val startError: StateFlow<String?> = gateway.startError

    private val _wifiBlocked = MutableStateFlow(false)

    /** True while the stored Wi-Fi-only setting is on and the current network is not Wi-Fi. */
    val wifiBlocked: StateFlow<Boolean> = _wifiBlocked.asStateFlow()

    init {
        val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun refresh() {
            val wifiOnly = settings.settings.value.wifiOnly
            _wifiBlocked.value = wifiOnly && !isOnWifi(manager)
        }
        runCatching {
            manager.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = refresh()
                    override fun onLost(network: Network) = refresh()
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
                },
            )
        }
        viewModelScope.launch { settings.settings.collect { refresh() } }
        refresh()
    }

    private fun isOnWifi(manager: ConnectivityManager): Boolean = try {
        val caps = manager.getNetworkCapabilities(manager.activeNetwork)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    } catch (e: Exception) {
        false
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
