package com.deeper.download.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A snapshot of the current default network, for the Wi-Fi-only rule. */
data class LinkState(val online: Boolean, val onWifi: Boolean, val metered: Boolean)

/** Tells the rest of the app whether the device currently has an internet-capable network. */
class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val state = MutableStateFlow(currentlyOnline())
    val online: StateFlow<Boolean> = state.asStateFlow()

    private val link = MutableStateFlow(currentLink())
    val linkState: StateFlow<LinkState> = link.asStateFlow()

    init {
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    state.value = true
                    link.value = currentLink()
                }

                override fun onLost(network: Network) {
                    state.value = false
                    link.value = currentLink()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    state.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    link.value = caps.toLinkState()
                }
            })
        }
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
        caps?.toLinkState() ?: LinkState(online = false, onWifi = false, metered = true)
    } catch (e: Exception) {
        LinkState(online = true, onWifi = false, metered = true)
    }

    private fun NetworkCapabilities.toLinkState(): LinkState = LinkState(
        online = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        onWifi = hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        metered = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
    )
}
