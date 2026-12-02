package com.deeper.download.browser

import android.content.Context
import com.deeper.download.engine.Io
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

data class FilterList(val id: String, val name: String, val url: String, val kind: BlockKind)

data class ListStatus(
    val list: FilterList,
    val ruleLines: Int,
    /** Epoch millis of the last successful download; 0 if the list was never downloaded. */
    val updatedAt: Long,
    val updating: Boolean = false,
    val failed: Boolean = false,
)

data class BlockCounts(val ads: Int = 0, val trackers: Int = 0, val popups: Int = 0)

/**
 * Owns the ad and tracker filter lists: loads them, downloads fresh copies about once a day,
 * remembers which sites are allowed, and counts what was blocked.
 */
class ProtectionManager(
    private val context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("protection", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "filters").apply { mkdirs() }

    @Volatile
    var engine: FilterEngine = FilterEngine.EMPTY
        private set

    private val _enabled = MutableStateFlow(prefs.getBoolean(K_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _allowed = MutableStateFlow(prefs.getStringSet(K_ALLOWED, emptySet()).orEmpty().toSet())
    val allowedSites: StateFlow<Set<String>> = _allowed.asStateFlow()

    private val _session = MutableStateFlow(BlockCounts())
    val session: StateFlow<BlockCounts> = _session.asStateFlow()

    private val _totals = MutableStateFlow(BlockCounts(prefs.getInt(K_ADS, 0), prefs.getInt(K_TRACKERS, 0), prefs.getInt(K_POPUPS, 0)))
    val totals: StateFlow<BlockCounts> = _totals.asStateFlow()

    private val _lists = MutableStateFlow(LISTS.map { ListStatus(it, 0, prefs.getLong(K_UPDATED + it.id, 0)) })
    val lists: StateFlow<List<ListStatus>> = _lists.asStateFlow()

    private var updateJob: Job? = null

    /** Loads what is on disk, then refreshes the lists in the background when they are older than a day. */
    fun start() {
        scope.launch {
            rebuild()
            val stale = _lists.value.any { System.currentTimeMillis() - it.updatedAt > DAY_MS }
            if (stale) updateNow()
        }
    }

    fun isActiveFor(host: String?): Boolean {
        if (!_enabled.value) return false
        if (host == null) return true
        return _allowed.value.none { Domains.isSameOrSub(host, it) }
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(K_ENABLED, value).apply()
    }

    fun setSiteAllowed(host: String, allowed: Boolean) {
        val base = Domains.base(host)
        _allowed.update { if (allowed) it + base else it.filterNot { d -> d == base }.toSet() }
        prefs.edit().putStringSet(K_ALLOWED, _allowed.value).apply()
    }

    fun isSiteAllowed(host: String?): Boolean = host != null && _allowed.value.any { Domains.isSameOrSub(host, it) }

    fun record(kind: BlockKind) {
        _session.update { if (kind == BlockKind.AD) it.copy(ads = it.ads + 1) else it.copy(trackers = it.trackers + 1) }
        _totals.update { if (kind == BlockKind.AD) it.copy(ads = it.ads + 1) else it.copy(trackers = it.trackers + 1) }
        saveTotalsSometimes()
    }

    fun recordPopup() {
        _session.update { it.copy(popups = it.popups + 1) }
        _totals.update { it.copy(popups = it.popups + 1) }
        saveTotalsSometimes()
    }

    private fun saveTotalsSometimes() {
        val t = _totals.value
        if ((t.ads + t.trackers + t.popups) % 25 == 0) flush()
    }

    /** Writes the lifetime counters; called every so often and when the app goes to the background. */
    fun flush() {
        val t = _totals.value
        prefs.edit().putInt(K_ADS, t.ads).putInt(K_TRACKERS, t.trackers).putInt(K_POPUPS, t.popups).apply()
    }

    fun updateNow(): Job {
        updateJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch {
            _lists.update { list -> list.map { it.copy(updating = true, failed = false) } }
            for (list in LISTS) {
                val ok = withContext(Io.dispatcher) { download(list) }
                _lists.update { all ->
                    all.map {
                        if (it.list.id != list.id) it
                        else if (ok) it.copy(updating = false, failed = false, updatedAt = prefs.getLong(K_UPDATED + list.id, 0))
                        else it.copy(updating = false, failed = true)
                    }
                }
            }
            rebuild()
        }
        updateJob = job
        return job
    }

    private fun download(list: FilterList): Boolean = try {
        val request = Request.Builder().url(list.url).header("Accept", "text/plain").build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            val tmp = File(dir, "${list.id}.tmp")
            var total = 0L
            tmp.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_LIST_BYTES) throw IOException("list too large")
                        out.write(buf, 0, n)
                    }
                }
            }
            // A real filter list has comment lines starting with "!" near the top; refuse anything else (error pages, redirects).
            val head = tmp.inputStream().use { input ->
                val buf = ByteArray(2048)
                val n = input.read(buf)
                if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
            }
            if (total < 1000 || !head.contains("!")) {
                tmp.delete()
                return false
            }
            val target = File(dir, "${list.id}.txt")
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            prefs.edit().putLong(K_UPDATED + list.id, System.currentTimeMillis()).apply()
            true
        }
    } catch (e: Exception) {
        File(dir, "${list.id}.tmp").delete()
        false
    }

    private suspend fun rebuild() = withContext(Io.dispatcher) {
        val builder = FilterEngine.Builder()
        val counts = HashMap<String, Int>()
        listOf("seed_ads.txt" to BlockKind.AD, "seed_trackers.txt" to BlockKind.TRACKER).forEach { (asset, kind) ->
            runCatching {
                context.assets.open("filters/$asset").bufferedReader().useLines { builder.addLines(it, kind) }
            }
        }
        for (list in LISTS) {
            val file = File(dir, "${list.id}.txt")
            if (!file.exists()) continue
            runCatching {
                var lines = 0
                file.bufferedReader().useLines { seq ->
                    builder.addLines(seq.onEach { if (it.isNotEmpty() && it[0] != '!' && it[0] != '[') lines++ }, list.kind)
                }
                counts[list.id] = lines
            }
        }
        engine = builder.build()
        _lists.update { all -> all.map { it.copy(ruleLines = counts[it.list.id] ?: 0) } }
    }

    companion object {
        val LISTS = listOf(
            FilterList("easylist", "EasyList", "https://easylist.to/easylist/easylist.txt", BlockKind.AD),
            FilterList("easyprivacy", "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", BlockKind.TRACKER),
        )
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val MAX_LIST_BYTES = 20L * 1024 * 1024
        private const val K_ENABLED = "enabled"
        private const val K_ALLOWED = "allowed"
        private const val K_ADS = "total_ads"
        private const val K_TRACKERS = "total_trackers"
        private const val K_POPUPS = "total_popups"
        private const val K_UPDATED = "updated_"
    }
}
