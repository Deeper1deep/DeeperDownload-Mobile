package com.deeper.download.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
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
 * is online but not validated. A detected login page ([captivePortal]) counts as not [online]:
 * nothing real can be downloaded through it, and saving its pages would corrupt files.
 */
data class LinkState(
    val online: Boolean,
    val onWifi: Boolean,
    val metered: Boolean,
    val validated: Boolean = online,
    val captivePortal: Boolean = false,
    val cellular: Boolean = false,
)

/** The [LinkState] for a network with these properties. */
internal fun linkStateOf(
    hasInternet: Boolean,
    validated: Boolean,
    captivePortal: Boolean,
    wifi: Boolean,
    cellular: Boolean,
    notMetered: Boolean,
): LinkState = LinkState(
    online = hasInternet && !captivePortal,
    onWifi = wifi,
    metered = !notMetered,
    validated = validated && !captivePortal,
    captivePortal = captivePortal,
    cellular = cellular,
)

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
    private val link = MutableStateFlow(currentLink())
    val linkState: StateFlow<LinkState> = link.asStateFlow()

    private val state = MutableStateFlow(currentlyOnline())
    val online: StateFlow<Boolean> = state.asStateFlow()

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
                // Since Android 8 the capabilities always follow onAvailable; only older versions need a query here.
                override fun onAvailable(network: Network) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) update(currentLink())
                }

                override fun onLost(network: Network) {
                    update(OFFLINE)
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    update(caps.toLinkState())
                }
            })
        }
    }

    /** Callbacks arrive on a system thread; the debounce runs on the main thread. */
    private fun update(next: LinkState) {
        link.value = next
        handler.post { debounce.onRaw(next.online) }
    }

    private fun currentlyOnline(): Boolean = currentLink().online

    private fun currentLink(): LinkState = try {
        val net = manager.activeNetwork
        val caps = net?.let { manager.getNetworkCapabilities(it) }
        caps?.toLinkState() ?: OFFLINE
    } catch (e: Exception) {
        LinkState(online = true, onWifi = false, metered = true, validated = true)
    }

    private fun NetworkCapabilities.toLinkState(): LinkState = linkStateOf(
        hasInternet = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        captivePortal = hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
        wifi = hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        cellular = hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
        notMetered = hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
    )

    private companion object {
        /** How long a lost network may stay lost before downloads treat it as gone. */
        const val OFFLINE_GRACE_MS = 3000L

        val OFFLINE = LinkState(online = false, onWifi = false, metered = true, validated = false)
    }
}
