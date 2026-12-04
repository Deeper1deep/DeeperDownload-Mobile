package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.HostRules
import com.deeper.download.engine.Io
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

enum class BlockKind { AD, TRACKER }

/** Totals of things that were really stopped. Nothing here is estimated. */
data class ProtectionStats(val ads: Int = 0, val trackers: Int = 0, val popups: Int = 0)

data class FilterListStatus(
    val builtInDomains: Int = 0,
    /** Domains from the last successful download; 0 when none was ever downloaded. */
    val downloadedDomains: Int = 0,
    /** Epoch millis of the last successful download, or 0. */
    val updatedAt: Long = 0,
)

sealed interface FilterUpdate {
    data object Idle : FilterUpdate
    data object Running : FilterUpdate
    data class Done(val domains: Int) : FilterUpdate
    data class Failed(val offline: Boolean) : FilterUpdate
}

/**
 * Decides which web requests to stop and keeps the protection counters, allowed sites and block lists.
 * It works on host names (the built-in list plus an optional downloaded one). It does not claim to be a full
 * content blocker: it cannot hide page elements or block ads served from the page's own domain.
 */
class ProtectionManager(context: Context, private val client: OkHttpClient) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("protection", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Io.dispatcher)
    private val listFile = File(appContext.filesDir, "filters/downloaded.txt")

    private val _enabled = MutableStateFlow(prefs.getBoolean(K_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _allowed = MutableStateFlow(prefs.getStringSet(K_ALLOWED, emptySet()).orEmpty().toSet())
    val allowedSites: StateFlow<Set<String>> = _allowed.asStateFlow()

    private val _stats = MutableStateFlow(
        ProtectionStats(prefs.getInt(K_ADS, 0), prefs.getInt(K_TRACKERS, 0), prefs.getInt(K_POPUPS, 0)),
    )
    val stats: StateFlow<ProtectionStats> = _stats.asStateFlow()

    private val _status = MutableStateFlow(FilterListStatus(updatedAt = prefs.getLong(K_UPDATED, 0)))
    val filterStatus: StateFlow<FilterListStatus> = _status.asStateFlow()

    private val _update = MutableStateFlow<FilterUpdate>(FilterUpdate.Idle)
    val updateState: StateFlow<FilterUpdate> = _update.asStateFlow()

    @Volatile private var enabledNow = _enabled.value
    @Volatile private var allowedNow: Set<String> = _allowed.value
    @Volatile private var adHosts: Set<String> = emptySet()
    @Volatile private var trackerHosts: Set<String> = emptySet()
    private var downloaded: Set<String> = emptySet()
    @Volatile private var builtInAds: Set<String> = emptySet()

    init {
        scope.launch {
            builtInAds = readAsset("filters/ads.txt")
            val trackers = readAsset("filters/trackers.txt")
            downloaded = if (listFile.exists()) runCatching { HostRules.parseList(listFile.readText()) }.getOrDefault(emptySet()) else emptySet()
            adHosts = builtInAds + downloaded
            trackerHosts = trackers
            _status.update { it.copy(builtInDomains = builtInAds.size + trackers.size, downloadedDomains = downloaded.size) }
        }
    }

    private fun readAsset(name: String): Set<String> =
        runCatching { appContext.assets.open(name).bufferedReader().use { HostRules.parseList(it.readText()) } }.getOrDefault(emptySet())

    // ---- Decisions (called from WebView's network threads) ----

    /** Returns what kind of block applies to a sub-request, or null to let it through. */
    fun classify(requestHost: String, pageHost: String?): BlockKind? {
        if (!enabledNow) return null
        if (pageHost != null && HostRules.matches(pageHost, allowedNow)) return null
        if (HostRules.sameSite(requestHost, pageHost)) return null
        return when {
            HostRules.matches(requestHost, trackerHosts) -> BlockKind.TRACKER
            HostRules.matches(requestHost, adHosts) -> BlockKind.AD
            else -> null
        }
    }

    /** True when popups on this page should be stopped. */
    fun shouldBlockPopups(pageHost: String?): Boolean =
        enabledNow && !(pageHost != null && HostRules.matches(pageHost, allowedNow))

    fun isSiteAllowed(host: String?): Boolean = host != null && HostRules.matches(host, _allowed.value)

    fun recordBlocked(kind: BlockKind) {
        _stats.update { if (kind == BlockKind.AD) it.copy(ads = it.ads + 1) else it.copy(trackers = it.trackers + 1) }
    }

    fun recordPopup() {
        _stats.update { it.copy(popups = it.popups + 1) }
    }

    /** Saves the counters. Called when a page finishes so it is not done once per blocked request. */
    fun flush() {
        val s = _stats.value
        prefs.edit().putInt(K_ADS, s.ads).putInt(K_TRACKERS, s.trackers).putInt(K_POPUPS, s.popups).apply()
    }

    fun resetStats() {
        _stats.value = ProtectionStats()
        flush()
    }

    // ---- Settings ----

    fun setEnabled(value: Boolean) {
        enabledNow = value
        _enabled.value = value
        prefs.edit().putBoolean(K_ENABLED, value).apply()
    }

    fun allowSite(host: String) {
        val h = HostRules.normalize(host)
        if (!HostRules.isValidHostname(h)) return
        setAllowed(_allowed.value + h)
    }

    fun removeAllowedSite(host: String) = setAllowed(_allowed.value - host)

    private fun setAllowed(next: Set<String>) {
        allowedNow = next
        _allowed.value = next
        prefs.edit().putStringSet(K_ALLOWED, next).apply()
    }

    // ---- Downloaded filter list ----

    /** Fetches the list again. The built-in list always stays; a failed download changes nothing. */
    suspend fun updateFilterList() {
        if (_update.value == FilterUpdate.Running) return
        _update.value = FilterUpdate.Running
        try {
            val text = withContext(Io.dispatcher) {
                val request = Request.Builder().url(LIST_URL).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("http ${resp.code}")
                    val body = resp.body ?: throw IOException("empty")
                    if (body.contentLength() > MAX_BYTES) throw IOException("too large")
                    body.source().readString(Charsets.UTF_8).also { if (it.length > MAX_BYTES) throw IOException("too large") }
                }
            }
            val parsed = HostRules.parseList(text)
            if (parsed.size < MIN_DOMAINS) throw IOException("list looks wrong")
            withContext(Io.dispatcher) {
                listFile.parentFile?.mkdirs()
                val tmp = File(listFile.parentFile, "downloaded.tmp")
                tmp.writeText(parsed.joinToString("\n"))
                if (!tmp.renameTo(listFile)) {
                    listFile.delete()
                    tmp.renameTo(listFile)
                }
            }
            downloaded = parsed
            adHosts = builtInAds + parsed
            val now = System.currentTimeMillis()
            prefs.edit().putLong(K_UPDATED, now).apply()
            _status.update { it.copy(downloadedDomains = parsed.size, updatedAt = now) }
            _update.value = FilterUpdate.Done(parsed.size)
        } catch (e: kotlinx.coroutines.CancellationException) {
            _update.value = FilterUpdate.Idle
            throw e
        } catch (e: Exception) {
            _update.value = FilterUpdate.Failed(offline = e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException)
        }
    }

    companion object {
        /** Peter Lowe's ad-server list (plain host names, free to use). */
        const val LIST_URL = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext"
        const val LIST_NAME = "Peter Lowe's Ad and tracking server list"
        private const val MAX_BYTES = 5L * 1024 * 1024
        private const val MIN_DOMAINS = 100
        private const val K_ENABLED = "enabled"
        private const val K_ALLOWED = "allowed"
        private const val K_ADS = "ads"
        private const val K_TRACKERS = "trackers"
        private const val K_POPUPS = "popups"
        private const val K_UPDATED = "updated"
    }
}
