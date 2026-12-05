package com.deeper.download.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.deeper.download.core.OfflineDebounce
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A snapshot of the current default network.
 *
 * [online] means a network that claims internet access exists. [validated] means Android has also
 * checked that the internet really works over it; a Wi-Fi without internet or behind a login page
 * is online but not validated.
 */
data class LinkState(val online: Boolean, val onWifi: Boolean, val metered: Boolean, val validated: Boolean = online)

/**
 * Tells the rest of the app whether the device currently has an internet-capable network.
 *
 * [online] does not flap: a network that disappears is reported as gone only if it stays gone for a
 * few seconds, so a Wi-Fi to mobile handover does not look like a failed connection (see
 * [OfflineDebounce]). Coming back online is reported at once.
 */
class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val handler = Handler(Looper.getMainLooper())
    private val state = MutableStateFlow(currentlyOnline())
    val online: StateFlow<Boolean> = state.asStateFlow()

    private val link = MutableStateFlow(currentLink())
    val linkState: StateFlow<LinkState> = link.asStateFlow()

    private val debounce = OfflineDebounce(
        graceMs = OFFLINE_GRACE_MS,
        schedule = { delay, block ->
            val task = Runnable { block() }
            handler.postDelayed(task, delay)
            ({ handler.removeCallbacks(task) })
        },
        publish = { state.value = it },
        initial = state.value,
    )

    init {
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    raw(true)
                    link.value = currentLink()
                }

                override fun onLost(network: Network) {
                    raw(false)
                    link.value = currentLink()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    raw(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                    link.value = caps.toLinkState()
                }
            })
        }
    }

    /** Callbacks arrive on a system thread; the debounce runs on the main thread. */
    private fun raw(online: Boolean) {
        handler.post { debounce.onRaw(online) }
    }

    private fun currentlyOnline(): Boolean = try {
        val net = manager.activeNetwork
        net != null && manager.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (e: Exception) {
        true
    }

    private fun currentLink(): LinkState = try {
        val net = manager.activeNetwork
        val caps = net?.let { manager.getNetworkCapabilities(it) }
        caps?.toLinkState() ?: LinkState(online = false, onWifi = false, metered = true, validated = false)
    } catch (e: Exception) {
        LinkState(online = true, onWifi = false, metered = true, validated = true)
    }

    private fun NetworkCapabilities.toLinkState(): LinkState = LinkState(
        online = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        onWifi = hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        metered = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
    )

    private companion object {
        /** How long a lost network may stay lost before downloads treat it as gone. */
        const val OFFLINE_GRACE_MS = 3000L
    }
}
