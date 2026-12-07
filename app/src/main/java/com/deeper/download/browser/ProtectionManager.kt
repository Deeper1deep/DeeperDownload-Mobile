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
    /** Whether the engine currently uses this list. */
    val enabled: Boolean = true,
    /** True for lists the user added; only those can be removed. */
    val custom: Boolean = false,
    /** True for the two lists bundled in the app; they are never downloaded or removed. */
    val seed: Boolean = false,
)

data class BlockCounts(val ads: Int = 0, val trackers: Int = 0, val popups: Int = 0)

/** What the privacy dashboard shows beyond the blocked counts. All numbers come from real requests seen by the engine. */
data class ProtectionStats(
    /** Requests the engine looked at while protection was active, since the app started. */
    val checked: Long,
    /** Blocked requests that came from a service worker, since the app started. */
    val serviceWorkerBlocked: Long,
    /** Blocked in the page the user is on (by site), since the app started. */
    val thisSite: BlockCounts,
)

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

    private val _lists = MutableStateFlow(
        (LISTS + loadCustomLists()).map {
            ListStatus(
                it,
                0,
                prefs.getLong(K_UPDATED + it.id, 0),
                enabled = prefs.getBoolean(K_LIST_ENABLED + it.id, true),
                custom = it.id.startsWith(CUSTOM_PREFIX),
            )
        },
    )
    val lists: StateFlow<List<ListStatus>> = _lists.asStateFlow()

    /** The bundled seed lists and their rule counts; they have no downloads and no switches. */
    private val _seedLists = MutableStateFlow(
        listOf(
            ListStatus(FilterList("seed_ads", "Built-in ad rules", "", BlockKind.AD), 0, 0, seed = true),
            ListStatus(FilterList("seed_trackers", "Built-in tracker rules", "", BlockKind.TRACKER), 0, 0, seed = true),
        ),
    )
    val seedLists: StateFlow<List<ListStatus>> = _seedLists.asStateFlow()

    private val _today = MutableStateFlow(loadTodayCounts())
    val today: StateFlow<BlockCounts> = _today.asStateFlow()

    private var updateJob: Job? = null

    // ---- Policy switches (every one changes what the browser does) ----

    private val _cosmetic = MutableStateFlow(prefs.getBoolean(K_COSMETIC, true))

    /** Hide ad boxes inside pages (cosmetic filtering). Network blocking is separate. */
    val cosmeticEnabled: StateFlow<Boolean> = _cosmetic.asStateFlow()

    private val _tracking = MutableStateFlow(prefs.getBoolean(K_TRACKING, true))

    /** Block requests that the tracker lists (EasyPrivacy and the built-in tracker rules) match. */
    val trackingProtection: StateFlow<Boolean> = _tracking.asStateFlow()

    private val _popups = MutableStateFlow(prefs.getBoolean(K_POPUP_BLOCK, true))

    /** Stop pop-ups and redirects nobody asked for. */
    val popupBlocking: StateFlow<Boolean> = _popups.asStateFlow()

    private val _jsOff = MutableStateFlow(prefs.getStringSet(K_JS_OFF, emptySet()).orEmpty().toSet())

    /** Registrable domains where JavaScript is switched off. */
    val jsDisabledSites: StateFlow<Set<String>> = _jsOff.asStateFlow()

    private val checkedCount = java.util.concurrent.atomic.AtomicLong()
    private val swBlockedCount = java.util.concurrent.atomic.AtomicLong()
    private val siteCounts = java.util.concurrent.ConcurrentHashMap<String, BlockCounts>()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Runnable>()

    /** Called (from any thread) whenever a switch, the site list or the engine changes, so open pages can refresh. */
    fun addPolicyListener(l: Runnable) { listeners.addIfAbsent(l) }

    fun removePolicyListener(l: Runnable) { listeners.remove(l) }

    private fun policyChanged() { listeners.forEach { runCatching { it.run() } } }

    fun setCosmeticEnabled(value: Boolean) {
        if (_cosmetic.value == value) return
        _cosmetic.value = value
        prefs.edit().putBoolean(K_COSMETIC, value).apply()
        policyChanged()
    }

    fun setTrackingProtection(value: Boolean) {
        _tracking.value = value
        prefs.edit().putBoolean(K_TRACKING, value).apply()
    }

    fun setPopupBlocking(value: Boolean) {
        _popups.value = value
        prefs.edit().putBoolean(K_POPUP_BLOCK, value).apply()
    }

    fun isJavaScriptAllowed(host: String?): Boolean =
        host == null || _jsOff.value.none { Domains.isSameOrSub(host, it) }

    fun setJavaScriptAllowed(host: String, allowed: Boolean) {
        val base = Domains.base(host)
        _jsOff.update { if (allowed) it.filterNot { d -> d == base }.toSet() else it + base }
        prefs.edit().putStringSet(K_JS_OFF, _jsOff.value).apply()
        policyChanged()
    }

    /**
     * The single place that decides about a request: protection must be on for the page's site, the engine
     * must match, and the tracker switch must allow a tracker block. Counts what it checks and what it blocks.
     * [fromServiceWorker] marks requests made by a service worker.
     */
    fun decide(url: String, pageHost: String?, type: ResourceType, fromServiceWorker: Boolean = false, explicitType: Boolean = false): BlockKind? {
        if (!isActiveFor(pageHost)) return null
        checkedCount.incrementAndGet()
        val kind = engine.check(url, pageHost, type, explicitType) ?: return null
        if (kind == BlockKind.TRACKER && !_tracking.value) return null
        if (fromServiceWorker) swBlockedCount.incrementAndGet()
        record(kind, pageHost)
        return kind
    }

    /** Whether opening [url] as a new window or as an unrequested redirect should be stopped; counts it when so. */
    fun decidePopup(url: String, pageHost: String?): Boolean {
        if (!_popups.value || !isActiveFor(pageHost)) return false
        if (engine.check(url, pageHost, ResourceType.POPUP) == null) return false
        recordPopup(pageHost)
        return true
    }

    /** True when an unrequested new window from this page should be refused (pop-up blocking on and protection active). */
    fun blocksUnrequestedWindows(pageHost: String?): Boolean = _popups.value && isActiveFor(pageHost)

    fun stats(pageHost: String?): ProtectionStats = ProtectionStats(
        checkedCount.get(),
        swBlockedCount.get(),
        pageHost?.let { siteCounts[Domains.base(it)] } ?: BlockCounts(),
    )

    private fun loadCustomLists(): List<FilterList> {
        val raw = prefs.getString(K_CUSTOM_LISTS, null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                runCatching {
                    val o = array.getJSONObject(i)
                    FilterList(o.getString("id"), o.getString("name"), o.getString("url"), BlockKind.AD)
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCustomLists() {
        val array = org.json.JSONArray()
        _lists.value.filter { it.custom }.forEach {
            array.put(org.json.JSONObject().put("id", it.list.id).put("name", it.list.name).put("url", it.list.url))
        }
        prefs.edit().putString(K_CUSTOM_LISTS, array.toString()).apply()
    }

    /** Switches one downloadable list on or off; the engine is rebuilt without it (or with it again). */
    fun setListEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean(K_LIST_ENABLED + id, enabled).apply()
        _lists.update { all -> all.map { if (it.list.id == id) it.copy(enabled = enabled) else it } }
        scope.launch { rebuild() }
    }

    /**
     * Adds a user filter list. Returns the created list, or null when the
     * address is not a valid https address (see the core validator) or a
     * list with the same address is already there. The new list is
     * downloaded in the background right away.
     */
    fun addCustomList(name: String, url: String): FilterList? {
        val valid = com.deeper.download.core.validateFilterListUrl(url) ?: return null
        if (_lists.value.any { it.list.url.equals(valid, ignoreCase = true) }) return null
        val seq = prefs.getInt(K_CUSTOM_SEQ, 0) + 1
        prefs.edit().putInt(K_CUSTOM_SEQ, seq).apply()
        val list = FilterList(CUSTOM_PREFIX + seq, name.trim().ifBlank { valid }, valid, BlockKind.AD)
        _lists.update { it + ListStatus(list, 0, 0, custom = true) }
        saveCustomLists()
        scope.launch {
            val ok = withContext(Io.dispatcher) { download(list) }
            _lists.update { all ->
                all.map {
                    if (it.list.id != list.id) it
                    else it.copy(failed = !ok, updatedAt = prefs.getLong(K_UPDATED + list.id, 0))
                }
            }
            rebuild()
        }
        return list
    }

    /** Removes a user-added list and its downloaded file. Built-in lists cannot be removed. */
    fun removeCustomList(id: String) {
        if (_lists.value.none { it.list.id == id && it.custom }) return
        _lists.update { all -> all.filterNot { it.list.id == id } }
        saveCustomLists()
        prefs.edit().remove(K_UPDATED + id).remove(K_LIST_ENABLED + id).apply()
        scope.launch {
            withContext(Io.dispatcher) { runCatching { File(dir, "$id.txt").delete() } }
            rebuild()
        }
    }

    /** Loads what is on disk, then refreshes the lists in the background when they are older than a day. */
    fun start() {
        scope.launch {
            // After an app update the lists are treated as stale, so they are downloaded again at once.
            val state = context.getSharedPreferences("app_state", Context.MODE_PRIVATE)
            if (state.getBoolean(K_RESET_PENDING, false)) {
                state.edit().putBoolean(K_RESET_PENDING, false).apply()
                markListsStale()
            }
            rebuild()
            val stale = _lists.value.any { System.currentTimeMillis() - it.updatedAt > DAY_MS }
            if (stale) updateNow()
        }
    }

    private fun markListsStale() {
        val e = prefs.edit()
        _lists.value.forEach { e.putLong(K_UPDATED + it.list.id, 0) }
        e.apply()
        _lists.update { all -> all.map { it.copy(updatedAt = 0) } }
    }

    /**
     * The "Reset ad blocker" action: rebuilds the engine from the lists on hand right away (the bundled copies
     * when nothing was downloaded) and downloads every list again. Switches, user rules and allowed sites are kept.
     */
    fun resetAdBlocker() {
        markListsStale()
        scope.launch {
            rebuild()
            updateNow()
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
        policyChanged()
    }

    fun setSiteAllowed(host: String, allowed: Boolean) {
        val base = Domains.base(host)
        _allowed.update { if (allowed) it + base else it.filterNot { d -> d == base }.toSet() }
        prefs.edit().putStringSet(K_ALLOWED, _allowed.value).apply()
        policyChanged()
    }

    fun isSiteAllowed(host: String?): Boolean = host != null && _allowed.value.any { Domains.isSameOrSub(host, it) }

    private fun bumpSite(pageHost: String?, kind: BlockKind?) {
        if (pageHost == null) return
        if (siteCounts.size > 500) siteCounts.clear()
        siteCounts.merge(Domains.base(pageHost), if (kind == BlockKind.AD) BlockCounts(ads = 1) else if (kind == BlockKind.TRACKER) BlockCounts(trackers = 1) else BlockCounts(popups = 1)) { a, b ->
            BlockCounts(a.ads + b.ads, a.trackers + b.trackers, a.popups + b.popups)
        }
    }

    fun record(kind: BlockKind, pageHost: String? = null) {
        bumpSite(pageHost, kind)
        _session.update { if (kind == BlockKind.AD) it.copy(ads = it.ads + 1) else it.copy(trackers = it.trackers + 1) }
        _totals.update { if (kind == BlockKind.AD) it.copy(ads = it.ads + 1) else it.copy(trackers = it.trackers + 1) }
        bumpToday(kind, popup = false)
        saveTotalsSometimes()
    }

    fun recordPopup(pageHost: String? = null) {
        bumpSite(pageHost, null)
        _session.update { it.copy(popups = it.popups + 1) }
        _totals.update { it.copy(popups = it.popups + 1) }
        bumpToday(null, popup = true)
        saveTotalsSometimes()
    }

    /** The current UTC day number; the "today" counters belong to one of these. */
    private fun todayKey(): Long = System.currentTimeMillis() / DAY_MS

    private fun loadTodayCounts(): BlockCounts =
        if (prefs.getLong(K_TODAY_DAY, -1L) == todayKey()) {
            BlockCounts(prefs.getInt(K_TODAY_ADS, 0), prefs.getInt(K_TODAY_TRACKERS, 0), prefs.getInt(K_TODAY_POPUPS, 0))
        } else {
            BlockCounts()
        }

    private fun bumpToday(kind: BlockKind?, popup: Boolean) {
        if (prefs.getLong(K_TODAY_DAY, -1L) != todayKey()) _today.value = BlockCounts()
        _today.update {
            when {
                popup -> it.copy(popups = it.popups + 1)
                kind == BlockKind.AD -> it.copy(ads = it.ads + 1)
                else -> it.copy(trackers = it.trackers + 1)
            }
        }
    }

    /** Clears the session, today and lifetime counters. */
    fun resetCounters() {
        siteCounts.clear()
        _session.value = BlockCounts()
        _totals.value = BlockCounts()
        _today.value = BlockCounts()
        prefs.edit()
            .putInt(K_ADS, 0).putInt(K_TRACKERS, 0).putInt(K_POPUPS, 0)
            .putLong(K_TODAY_DAY, todayKey())
            .putInt(K_TODAY_ADS, 0).putInt(K_TODAY_TRACKERS, 0).putInt(K_TODAY_POPUPS, 0)
            .apply()
    }

    private fun saveTotalsSometimes() {
        val t = _totals.value
        if ((t.ads + t.trackers + t.popups) % 25 == 0) flush()
    }

    /** Writes the lifetime and today counters; called every so often and when the app goes to the background. */
    fun flush() {
        val t = _totals.value
        val d = _today.value
        prefs.edit()
            .putInt(K_ADS, t.ads).putInt(K_TRACKERS, t.trackers).putInt(K_POPUPS, t.popups)
            .putLong(K_TODAY_DAY, todayKey())
            .putInt(K_TODAY_ADS, d.ads).putInt(K_TODAY_TRACKERS, d.trackers).putInt(K_TODAY_POPUPS, d.popups)
            .apply()
    }

    /** The lists that can be downloaded: the built-in ones plus the user's own. */
    private fun downloadableLists(): List<FilterList> = _lists.value.map { it.list }

    fun updateNow(): Job {
        updateJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch {
            _lists.update { list -> list.map { it.copy(updating = true, failed = false) } }
            for (list in downloadableLists()) {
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

    private val userRulesFile get() = File(dir, "user_rules.txt")

    /** The user's own blocking rules, exactly as stored (empty when there are none). */
    fun userRulesText(): String = runCatching {
        if (userRulesFile.exists()) userRulesFile.readText() else ""
    }.getOrDefault("")

    /** Saves the user's own rules and rebuilds the engine with them. Lines the engine cannot parse are ignored by it. */
    fun setUserRules(text: String) {
        scope.launch {
            withContext(Io.dispatcher) { runCatching { userRulesFile.writeText(text) } }
            rebuild()
        }
    }

    private suspend fun rebuild() = withContext(Io.dispatcher) {
        val builder = FilterEngine.Builder()
        val counts = HashMap<String, Int>()
        val seedCounts = HashMap<String, Int>()
        listOf("seed_ads" to "seed_ads.txt", "seed_trackers" to "seed_trackers.txt").forEach { (id, asset) ->
            val kind = if (id == "seed_ads") BlockKind.AD else BlockKind.TRACKER
            runCatching {
                var lines = 0
                context.assets.open("filters/$asset").bufferedReader().useLines { seq ->
                    builder.addLines(seq.onEach { if (it.isNotEmpty() && it[0] != '!' && it[0] != '[') lines++ }, kind)
                }
                seedCounts[id] = lines
            }
        }
        for (status in _lists.value) {
            val list = status.list
            val file = File(dir, "${list.id}.txt")
            // No downloaded copy: use the copy bundled in the app (built-in lists only), so a fresh install or a reset is never unprotected.
            val hasBundled = !status.custom && runCatching { context.assets.open("filters/${list.id}.txt").close(); true }.getOrDefault(false)
            val reader: (() -> java.io.BufferedReader)? = when {
                file.exists() -> { { file.bufferedReader() } }
                hasBundled -> { { context.assets.open("filters/${list.id}.txt").bufferedReader() } }
                else -> null
            }
            if (reader == null) continue
            runCatching {
                var lines = 0
                reader().useLines { seq ->
                    val counted = seq.onEach { if (it.isNotEmpty() && it[0] != '!' && it[0] != '[') lines++ }
                    // A switched-off list is counted for display but kept out of the engine.
                    if (status.enabled) builder.addLines(counted, list.kind) else counted.forEach { }
                }
                counts[list.id] = lines
            }
        }
        if (userRulesFile.exists()) {
            runCatching {
                userRulesFile.bufferedReader().useLines { builder.addLines(it, BlockKind.AD) }
            }
        }
        engine = builder.build()
        policyChanged()
        _lists.update { all -> all.map { it.copy(ruleLines = counts[it.list.id] ?: 0) } }
        _seedLists.update { all -> all.map { it.copy(ruleLines = seedCounts[it.list.id] ?: 0) } }
    }

    companion object {
        val LISTS = listOf(
            FilterList("easylist", "EasyList", "https://easylist.to/easylist/easylist.txt", BlockKind.AD),
            FilterList("easyprivacy", "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", BlockKind.TRACKER),
        )
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val MAX_LIST_BYTES = 20L * 1024 * 1024
        const val K_RESET_PENDING = "ads_reset_pending"
        private const val K_ENABLED = "enabled"
        private const val K_COSMETIC = "cosmetic_enabled"
        private const val K_TRACKING = "tracking_protection"
        private const val K_POPUP_BLOCK = "popup_blocking"
        private const val K_JS_OFF = "js_off_sites"
        private const val K_ALLOWED = "allowed"
        private const val K_ADS = "total_ads"
        private const val K_TRACKERS = "total_trackers"
        private const val K_POPUPS = "total_popups"
        private const val K_UPDATED = "updated_"
        private const val K_LIST_ENABLED = "list_enabled_"
        private const val K_CUSTOM_LISTS = "custom_lists"
        private const val K_CUSTOM_SEQ = "custom_seq"
        private const val CUSTOM_PREFIX = "custom"
        private const val K_TODAY_DAY = "today_day"
        private const val K_TODAY_ADS = "today_ads"
        private const val K_TODAY_TRACKERS = "today_trackers"
        private const val K_TODAY_POPUPS = "today_popups"
    }
}
