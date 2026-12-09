package com.deeper.download.platform

import android.os.CancellationSignal
import android.os.SystemClock
import com.deeper.download.core.HOLD_REASON_WIFI_ONLY
import com.deeper.download.core.RateLimiter
import com.deeper.download.core.RequestContext
import com.deeper.download.core.ResourceLimits
import com.deeper.download.core.ScheduleVerdict
import com.deeper.download.core.SpeedMeter
import com.deeper.download.core.evaluateSchedule
import com.deeper.download.core.cleanFileName
import com.deeper.download.core.FileCategory
import com.deeper.download.core.prepareEditedName
import com.deeper.download.core.renamedFileName
import com.deeper.download.core.retryDelayMs
import com.deeper.download.core.sanitizedCandidateName
import com.deeper.download.core.shouldRestartOn416
import com.deeper.download.core.uniqueFileName
import com.deeper.download.core.wifiHoldApplies
import com.deeper.download.engine.BlockedRedirectException
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.DownloadDiagnostics
import com.deeper.download.engine.DownloadEvent
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.isTrimmed
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.FfmpegTool
import com.deeper.download.engine.DownloadStore
import com.deeper.download.engine.DownloadTarget
import com.deeper.download.engine.TrackMerger
import com.deeper.download.engine.FileTarget
import com.deeper.download.core.isDashKey
import com.deeper.download.engine.DashDownloader
import com.deeper.download.engine.HlsDownloader
import com.deeper.download.engine.Io
import com.deeper.download.engine.MediaMuxerTrackMuxer
import com.deeper.download.engine.MergeException
import com.deeper.download.engine.QualityGoneException
import com.deeper.download.engine.SegmentedDownloader
import com.deeper.download.engine.TrackMuxer
import com.deeper.download.engine.hostOfUrl
import com.deeper.download.engine.verifyMergedOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Owns the download list. Decides what runs now (queue and concurrency), keeps the list on disk,
 * and reacts to the network going away and coming back.
 */
class DownloadEngine(
    private val settings: SettingsRepository,
    private val saver: FileSaver,
    private val network: NetworkMonitor,
    private val notifier: Notifier,
    private val store: DownloadStore,
    private val metaDir: File,
    private val startService: () -> Unit,
    /** The request context for a download (page URL, live User-Agent), read each time a download starts and re-derived on resume from the stored referer. Runtime-only; nothing about it is persisted. */
    private val contextFor: (DownloadItem) -> RequestContext? = { null },
    /** Arms the one scheduler wake-up at an epoch-millisecond time, replacing any earlier one; null cancels it. */
    private val wake: (Long?) -> Unit = {},
    /** The shared HTTP client. Required, with no default: a bare `Http.newClient()` has no browser-session interceptor, and silently using one here used to be the no-cookie trap. */
    client: OkHttpClient,
    /**
     * Re-captures a fresher URL for a download whose URL expired (D24,
     * engine half): called at most once per run when a transfer fails
     * with 403/410, with the failed item. The browser layer supplies one
     * that re-scans the originating page; the engine only accepts a
     * result for the same media (same host + path) and records a
     * `refreshed` event. Null (the default) keeps today's behaviour:
     * the failure is terminal for the item. The browser half is P2.
     */
    private val refreshUrl: (suspend (DownloadItem) -> String?)? = null,
    /** Picks the file to download for a video page (playlist entries are added as pages and resolved when they start). */
    private val resolvePage: (suspend (pageUrl: String, isPrivate: Boolean) -> Candidate?)? = null,
    /**
     * Where paired-download temp files (video/audio legs, merged
     * output) live. Null (the default) uses a `merge_tmp` subfolder of
     * [metaDir]; production passes the app cache directory. Temp files
     * are deleted only after the merged output is verified and copied
     * to the destination, so a failed or cancelled merge can resume
     * its legs instead of re-downloading them.
     */
    private val mergeTempDir: File? = null,
    /** Merges paired video/audio legs. Injectable (a fake in tests) so merge behaviour is testable without MediaMuxer. */
    private val trackMuxer: TrackMuxer = MediaMuxerTrackMuxer(),
) {
    /**
     * The browser layer's recapture hook (D24, browser half, P2): set by the browser view model
     * once it exists, since the engine is built in `DeeperApp` before any view model. Used only
     * when the constructor hook is null. The engine still accepts only a fresher URL for the
     * same media (same host + path) and records a `refreshed` event.
     */
    var refreshUrlHook: (suspend (DownloadItem) -> String?)? = null

    /**
     * Set by the browser view model: the Referer/Origin/User-Agent the page's player sent when it
     * requested a (fresh) address, or empty. Merged into a download's headers when its link is
     * refreshed, so the new link is fetched the way the page fetched it.
     */
    var headersForUrlHook: ((String) -> Map<String, String>)? = null
    /**
     * Fresh key resolution for paired YouTube downloads: given the
     * source page and the stored stable quality key, returns the fresh
     * video URL and audio URL (null for combined/audio-only), or null
     * when the quality cannot be re-resolved. Set by `DeeperApp` from
     * [YouTubeKeyResolver] over a bounded extraction that bypasses the
     * extraction cache. On a 403/410 this hook is tried *instead of*
     * [refreshUrl]/[refreshUrlHook] — the one fresh-resolution attempt
     * — because only key resolution can replace both URLs of a pair.
     * When it throws [QualityGoneException] the item fails with
     * `quality_gone` instead of silently downgrading. Null (the
     * default, e.g. in tests without a resolver) keeps the existing
     * URL-refresh behaviour: the video URL alone is refreshed by the
     * hook, and the audio URL keeps its stored value.
     */
    var youTubeKeyResolver: (suspend (page: String, key: String) -> Pair<String, String?>?)? = null
    private class StorageException(cause: Throwable) : IOException(cause)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lowMemory = ResourceLimits.isLowMemory(Runtime.getRuntime().maxMemory())
    private val downloader = SegmentedDownloader(client)
    private val hls = HlsDownloader(client)
    private val dash = DashDownloader(client)

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val _clockWaiting = MutableStateFlow(false)

    /** True while queued downloads wait only for the schedule window to open. */
    val clockWaiting: StateFlow<Boolean> = _clockWaiting.asStateFlow()

    /** The wake-up currently armed through [wake]. Guarded by `this` (only [pump] touches it). */
    private var wakeAt: Long? = null

    private val _speedHistory = MutableStateFlow<List<Long>>(emptyList())

    /** Total speed, one sample per second, newest last. */
    val speedHistory: StateFlow<List<Long>> = _speedHistory.asStateFlow()

    /** Running jobs by download id. Guarded by `this`. */
    private val jobs = HashMap<Long, Job>()
    private val itemLimiters = ConcurrentHashMap<Long, RateLimiter>()
    private val globalLimiter = RateLimiter(0)
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    private val saveLock = Any()

    /** Serializes the destination-stage name check + target creation in [openTarget] (D30). */
    private val destinationLock = Any()
    private val lastId = AtomicLong(0)

    init {
        metaDir.mkdirs()
        val restored = store.load().map(::restore)
        lastId.set(restored.maxOfOrNull { it.id } ?: 0)
        _items.value = restored
        // Half-written entries no download refers to any more (the app was killed, a download was
        // removed mid-run) are cleaned up in the background.
        if (!store.loadWasDamaged) {
            scope.launch(Io.dispatcher) { runCatching { saver.sweepAbandonedPending(_items.value.mapNotNull { it.targetRef }) } }
        }

        // D32: a previous run may have died mid-download, leaving resume
        // data and half-written files with no live item. Clean them up
        // once, best-effort, without ever failing engine start.
        // Skipped when the list itself was damaged: files of an entry that could not be read are kept.
        val startedAt = System.currentTimeMillis()
        if (!store.loadWasDamaged) {
            scope.launch {
                withContext(Io.dispatcher) { cleanupOrphans(restored, startedAt) }
            }
        }

        scope.launch {
            for (signal in dirty) {
                persistNow()
                delay(SAVE_INTERVAL_MS)
            }
        }
        scope.launch {
            settings.settings.collect { s ->
                globalLimiter.bytesPerSecond = s.globalSpeedLimitBps
                pump()
                applyWifiHold()
            }
        }
        scope.launch { network.online.collect { onNetwork(it) } }
        scope.launch { network.linkState.collect { applyWifiHold() } }
        scope.launch {
            _items.map { list -> list.any { it.status == DownloadStatus.DOWNLOADING } }
                .distinctUntilChanged()
                .collectLatest { running -> sampleSpeed(running) }
        }
    }

    // ---- Public controls ----

    /**
     * The name [fileName] would actually be saved as in its destination
     * (D30 duplicate numbering included), using the same
     * [FileSaver.effectiveName] rule the download path applies at save
     * time, with the current settings. Display-only: callers show the
     * result before a download starts; the download itself still goes
     * through [add] and the saver. Returns [fileName] unchanged when the
     * destination cannot be listed.
     */
    suspend fun previewEffectiveName(fileName: String, category: FileCategory): String {
        val s = settings.settings.value
        return withContext(Io.dispatcher) {
            saver.effectiveName(fileName, category, s.folderPerType, s.saveFolderUri)
        }
    }

    /**
     * Adds files to the queue and returns their ids. Every incoming name
     * goes through the shared naming rule (D28): a single-candidate
     * override is sanitized and given the candidate's correct extension,
     * and every candidate name is sanitized defensively, so Add-Link,
     * batch import, and future callers cannot bypass the rules. Name
     * allocation is serialized: concurrent adds of the same name get
     * distinct names (D30).
     */
    fun add(candidates: List<Candidate>, nameOverride: String? = null, startPaused: Boolean = false): List<Long> {
        val now = System.currentTimeMillis()
        val s = settings.settings.value
        val ids = ArrayList<Long>()
        synchronized(this) {
            val taken = HashSet(_items.value.map { it.fileName })
            val list = ArrayList<DownloadItem>()
            for (c in candidates) {
                // The same file already queued or running is one job, not two (a double tap, a repeated share).
                val running = findActiveDuplicate(_items.value + list, c)
                if (running != null) {
                    ids += running.id
                    continue
                }
                val name = addFileName(c.fileName, nameOverride.takeIf { candidates.size == 1 }, taken)
                taken += name
                list += DownloadItem(
                    id = nextId(),
                    url = c.url,
                    fileName = name,
                    mimeType = c.mimeType,
                    category = c.category,
                    totalBytes = c.sizeBytes,
                    downloadedBytes = 0,
                    status = if (startPaused) DownloadStatus.PAUSED else DownloadStatus.QUEUED,
                    validator = c.validator,
                    connections = s.connections,
                    createdAt = now,
                    isStream = c.isStream,
                    referer = c.referer,
                    isPrivate = c.isPrivate,
                    audioUrl = c.audioUrl,
                    headers = c.headers,
                    toMp3 = c.toMp3,
                    trimStartMs = c.trimStartMs,
                    trimEndMs = c.trimEndMs,
                    resolveLater = c.resolveLater,
                    events = listOf(DownloadEvent(now, DownloadEvent.ADDED)),
                    audioFileName = c.audioFileName,
                    mergeContainer = c.mergeContainer,
                    sourceKey = c.sourceKey,
                    sourcePage = c.sourcePage,
                )
                ids += list.last().id
            }
            _items.update { it + list }
            markDirty()
        }
        persistSoon()
        pump()
        return ids
    }

    fun pause(ids: Collection<Long>) {
        ids.forEach { id ->
            update(id) {
                // SAVING is pausable too (D32): the job is cancelled
                // below, and a resume re-runs the transfer, which
                // re-verifies an assembled file or re-downloads.
                if (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.WAITING_NETWORK || it.status == DownloadStatus.SAVING) {
                    it.copy(status = DownloadStatus.PAUSED, speedBps = 0, activeConnections = 0, holdReason = null).withEvent(DownloadEvent.PAUSED)
                } else {
                    it
                }
            }
            cancelJob(id)
        }
        persistSoon()
        pump()
    }

    fun resume(ids: Collection<Long>) {
        ids.forEach { id ->
            update(id) {
                if (it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED) {
                    it.copy(status = DownloadStatus.QUEUED, errorCode = null, holdReason = null)
                } else {
                    it
                }
            }
        }
        persistSoon()
        pump()
    }

    fun retry(ids: Collection<Long>) = resume(ids)

    /**
     * Pauses everything pausable (D32): every status except completed,
     * failed, and already-paused — including SAVING, which [pause]
     * now handles. Resuming is the mirror: [resumeAll] covers paused
     * *and* failed items, exactly like [retry].
     */
    fun pauseAll() = pause(idsToPauseAll(_items.value))

    fun resumeAll() = resume(idsToResumeAll(_items.value))

    /** Stops the downloads, forgets them and deletes their partial data. The finished file is only deleted when asked. */
    fun remove(ids: Set<Long>, deleteFile: Boolean) {
        scope.launch {
            for (id in ids) {
                val item = _items.value.firstOrNull { it.id == id } ?: continue
                val job = synchronized(this@DownloadEngine) { jobs[id] }
                _items.update { list -> list.filterNot { it.id == id } }
                persistNow()
                job?.cancelAndJoin()
                metaFile(id).delete()
                deleteJoinFiles(id)
                deleteLegTemps(id)
                itemLimiters.remove(id)
                // A half-written file is useless, so it always goes; a finished one only when asked.
                val unfinished = item.targetRef
                val saved = item.savedUri
                withContext(Io.dispatcher) {
                    if (unfinished != null) saver.delete(unfinished)
                    if (deleteFile && saved != null) saver.delete(saved)
                }
            }
            markDirty()
            pump()
        }
    }

    fun setSpeedLimit(id: Long, bytesPerSecond: Long) {
        update(id) { it.copy(speedLimitBps = bytesPerSecond) }
        itemLimiters[id]?.bytesPerSecond = bytesPerSecond
    }

    /** Re-runs the start decision, e.g. when the schedule's wake-up fires or the phone has booted. */
    fun recheckSchedule() = pump()

    fun get(id: Long): DownloadItem? = _items.value.firstOrNull { it.id == id }

    /**
     * Renames a finished download: the stored file gets the new name and the
     * record follows. The name is sanitized and made collision-free by
     * [renamedFileName] against the other downloads' names. Returns null on
     * success, or a reason code: `not_finished`, `no_change`, `missing`
     * (the file is gone) or `storage` (the rename itself failed).
     */
    suspend fun rename(id: Long, newName: String): String? {
        val item = get(id) ?: return "missing"
        if (item.status != DownloadStatus.COMPLETED) return "not_finished"
        val saved = item.savedUri ?: return "missing"
        val others = _items.value.filter { it.id != id }.map { it.fileName }.toSet()
        val target = renamedFileName(item.fileName, newName, others) ?: return "no_change"
        val renamed = try {
            withContext(Io.dispatcher) { saver.rename(saved, target) }
        } catch (e: IOException) {
            return if (withContext(Io.dispatcher) { saver.exists(saved) }) "storage" else "missing"
        }
        update(id) { it.copy(fileName = target, savedUri = renamed.uri, savedPath = renamed.displayPath) }
        return null
    }

    /** True when the saved file of a finished download is still on the device. */
    suspend fun fileStillExists(item: DownloadItem): Boolean {
        val saved = item.savedUri ?: return false
        return withContext(Io.dispatcher) { saver.exists(saved) }
    }

    // ---- Scheduling ----

    @Synchronized
    private fun pump() {
        if (!network.online.value) {
            _items.update { list -> list.map { if (it.status == DownloadStatus.QUEUED) it.copy(status = DownloadStatus.WAITING_NETWORK) else it } }
            return
        }
        if (wifiHoldActive()) {
            _items.update { list ->
                list.map {
                    if (it.status == DownloadStatus.QUEUED) {
                        it.copy(status = DownloadStatus.WAITING_NETWORK, holdReason = HOLD_REASON_WIFI_ONLY)
                    } else {
                        it
                    }
                }
            }
            return
        }
        val queued = _items.value.filter { it.status == DownloadStatus.QUEUED }.sortedBy { it.createdAt }
        // The global schedule: outside its window queued items simply stay queued, and a wake-up is armed for the next start.
        val verdict = if (queued.isEmpty()) ScheduleVerdict.Run else scheduleVerdict()
        _clockWaiting.value = verdict is ScheduleVerdict.WaitForClock
        val wakeTime = (verdict as? ScheduleVerdict.WaitForClock)?.at
        if (wakeTime != wakeAt) {
            wakeAt = wakeTime
            wake(wakeTime)
        }
        if (verdict !is ScheduleVerdict.Run) return
        val max = ResourceLimits.maxDownloads(settings.settings.value.maxConcurrent, lowMemory)
        for (item in queued) {
            if (jobs.size >= max) break
            if (jobs.containsKey(item.id)) continue
            launchJob(item)
        }
    }

    /** The connections one download may open: its setting, held to the shared resource limits. */
    private fun connectionsFor(setting: Int): Int =
        ResourceLimits.connectionsFor(setting, ResourceLimits.maxDownloads(settings.settings.value.maxConcurrent, lowMemory), lowMemory)

    private fun scheduleVerdict(): ScheduleVerdict {
        val s = settings.settings.value
        val link = network.linkState.value
        val now = System.currentTimeMillis()
        val offsetMinutes = TimeZone.getDefault().getOffset(now) / 60_000
        return evaluateSchedule(s.schedule, s.wifiOnly, now, offsetMinutes, onWifi = link.onWifi && !link.metered)
    }

    private fun launchJob(item: DownloadItem) {
        val event = if (item.downloadedBytes > 0) DownloadEvent.RESUMED else DownloadEvent.STARTED
        update(item.id) { it.copy(status = DownloadStatus.DOWNLOADING, errorCode = null, holdReason = null, diagnostics = null).withEvent(event) }
        startService()
        jobs[item.id] = scope.launch {
            try {
                run(item.id)
            } finally {
                synchronized(this@DownloadEngine) { jobs.remove(item.id) }
                pump()
            }
        }
    }

    private fun cancelJob(id: Long) {
        synchronized(this) { jobs[id] }?.cancel()
    }

    /** True while the Wi-Fi-only setting holds downloads on the current network. */
    private fun wifiHoldActive(): Boolean {
        val link = network.linkState.value
        return wifiHoldApplies(settings.settings.value.wifiOnly, link.onWifi, link.metered)
    }

    /**
     * Applies the Wi-Fi-only rule: while it holds, running downloads are
     * parked in WAITING_NETWORK with the reason kept on the item; when it
     * lifts, held downloads go back to the queue on their own.
     */
    private fun applyWifiHold() {
        if (wifiHoldActive()) {
            val running = _items.value.filter { it.status == DownloadStatus.DOWNLOADING }.map { it.id }
            running.forEach { id ->
                update(id) {
                    it.copy(
                        status = DownloadStatus.WAITING_NETWORK,
                        holdReason = HOLD_REASON_WIFI_ONLY,
                        speedBps = 0,
                        activeConnections = 0,
                    ).withEvent(DownloadEvent.WIFI_HOLD)
                }
                cancelJob(id)
            }
            pump()
        } else {
            var released = false
            _items.update { list ->
                list.map {
                    if (it.status == DownloadStatus.WAITING_NETWORK && it.holdReason != null) {
                        released = true
                        it.copy(status = DownloadStatus.QUEUED, holdReason = null)
                    } else {
                        it
                    }
                }
            }
            if (released) {
                markDirty()
                pump()
            }
        }
    }

    private fun onNetwork(online: Boolean) {
        if (online) {
            _items.update { list -> list.map { if (it.status == DownloadStatus.WAITING_NETWORK) it.copy(status = DownloadStatus.QUEUED) else it } }
            markDirty()
            pump()
        } else {
            val running = _items.value.filter { it.status == DownloadStatus.DOWNLOADING }.map { it.id }
            running.forEach { id ->
                update(id) {
                    it.copy(status = DownloadStatus.WAITING_NETWORK, speedBps = 0, activeConnections = 0).withEvent(DownloadEvent.NETWORK_LOST)
                }
                cancelJob(id)
            }
            _items.update { list -> list.map { if (it.status == DownloadStatus.QUEUED) it.copy(status = DownloadStatus.WAITING_NETWORK) else it } }
            markDirty()
        }
    }

    // ---- One download ----

    private suspend fun run(id: Long) {
        var attempt = 0
        var refreshedOnce = false
        var restartedOn416 = false
        var progressMark = get(id)?.downloadedBytes ?: 0
        while (true) {
            try {
                transfer(id)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: DashDownloader.QualityGone) {
                fail(id, "quality_gone")
                return
            } catch (e: SegmentedDownloader.HttpStatusException) {
                if (shouldRestartOn416(e.code, get(id)?.downloadedBytes ?: 0, restartedOn416)) {
                    // The partial file no longer fits what the server has: start over, once.
                    restartedOn416 = true
                    discardPartial(id)
                    update(id) { it.withEvent(DownloadEvent.RETRY, "restart") }
                    continue
                }
                // An expired signed URL is the most common 403/410.
                // Paired YouTube downloads resolve their stored quality
                // key first: one fresh extraction replaces BOTH URLs.
                // That attempt is the one fresh-resolution attempt for
                // this run — when the resolver is wired, the URL hook
                // below is not also tried. A quality that is gone fails
                // as `quality_gone`, never as a silent downgrade.
                if ((e.code == 403 || e.code == 410) && !refreshedOnce) {
                    refreshedOnce = true
                    val current = get(id)
                    val resolver = youTubeKeyResolver
                    if (current != null && resolver != null && current.sourceKey != null && current.sourcePage != null &&
                        // A DASH key names a representation in the manifest, not a YouTube quality.
                        !isDashKey(current.sourceKey)
                    ) {
                        val resolved = try {
                            resolver(current.sourcePage, current.sourceKey)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (q: QualityGoneException) {
                            fail(id, "quality_gone", diagnosticsFor(e))
                            return
                        } catch (ex: Exception) {
                            null
                        }
                        if (resolved != null && resolved.first != current.url) {
                            update(id) {
                                it.copy(
                                    url = resolved.first,
                                    audioUrl = resolved.second,
                                    downloadedBytes = 0,
                                    diagnostics = DownloadDiagnostics(
                                        stage = e.stage,
                                        host = hostOfUrl(e.requestUrl),
                                        httpCode = e.code,
                                        refreshed = true,
                                        thirdPartyCookiesBlocked = settings.settings.value.blockThirdPartyCookies &&
                                            (e.code == 401 || e.code == 403),
                                    ),
                                ).withEvent(DownloadEvent.REFRESHED)
                            }
                            // Fresh URLs invalidate the paired legs'
                            // resume data: both legs restart, like the
                            // existing single-file refresh, which also
                            // resets downloaded bytes to 0.
                            deleteLegTemps(id)
                            persistNow()
                            attempt = 0
                            continue
                        }
                        fail(id, "http:${e.code}", diagnosticsFor(e))
                        return
                    }
                    // No key resolver (or no stored key): the existing
                    // recapture hook, which swaps the video URL only.
                    val refresher = refreshUrl ?: refreshUrlHook
                    if (refresher != null) {
                        val fresh = try {
                            if (current != null) refresher(current) else null
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (ex: Exception) {
                            null
                        }
                        if (current != null && fresh != null && fresh != current.url && sameMediaKey(current.url, fresh)) {
                            update(id) {
                                it.copy(
                                    url = fresh,
                                    headers = it.headers + runCatching { headersForUrlHook?.invoke(fresh) }.getOrNull().orEmpty(),
                                    downloadedBytes = 0,
                                    diagnostics = DownloadDiagnostics(
                                        stage = e.stage,
                                        host = hostOfUrl(e.requestUrl),
                                        httpCode = e.code,
                                        refreshed = true,
                                        thirdPartyCookiesBlocked = settings.settings.value.blockThirdPartyCookies &&
                                            (e.code == 401 || e.code == 403),
                                    ),
                                ).withEvent(DownloadEvent.REFRESHED)
                            }
                            persistNow()
                            attempt = 0
                            continue
                        }
                    }
                }
                fail(id, "http:${e.code}", diagnosticsFor(e))
                return
            } catch (e: MergeException) {
                // The merge failed after (or during) the legs: the
                // sources are kept, the partial output is deleted by
                // the muxer, and a retry re-runs the merge (the legs
                // resume from their own resume data).
                fail(
                    id,
                    "merge",
                    DownloadDiagnostics(stage = "merge", host = hostOfUrl(get(id)?.url)),
                )
                return
            } catch (e: StorageException) {
                fail(id, "storage")
                return
            } catch (e: HlsDownloader.UnsupportedStreamException) {
                fail(id, "stream")
                return
            } catch (e: BlockedRedirectException) {
                fail(id, "redirect")
                return
            } catch (e: IOException) {
                // A pause or removal closes sockets and files: that is not a failure.
                currentCoroutineContext().ensureActive()
                if (isNoSpaceError(e)) {
                    fail(id, "storage")
                    return
                }
                // TLS, DNS and timeout failures keep their own codes (D23). Only a rejected
                // certificate is final: timeouts, failed lookups and dropped TLS connections are
                // what a weak or changing network looks like, so they are retried first.
                val code = tlsDnsTimeoutCode(e)
                if (isRejectedCertificate(e)) {
                    fail(id, "tls")
                    return
                }
                if (!network.online.value) {
                    // The network watcher already moved this download to "waiting for network".
                    return
                }
                if (!network.linkState.value.validated) {
                    // Connected, but Android has not confirmed that the internet works (a Wi-Fi without
                    // internet, a login page). Do not burn retries: wait, keep the partial file and
                    // try again once the network is confirmed, or after a pause if it never is.
                    parkUntilNetworkConfirmed(id)
                    return
                }
                // Attempts count failures without progress, so a long download on a poor line
                // is not given up on after a handful of drops spread over hours.
                val done = get(id)?.downloadedBytes ?: 0
                if (done > progressMark) attempt = 0
                progressMark = done
                attempt++
                if (attempt > MAX_AUTO_RETRIES) {
                    fail(id, code ?: "network")
                    return
                }
                update(id) { it.withEvent(DownloadEvent.RETRY, attempt.toString()) }
                delay(retryDelayMs(attempt - 1, null, Random.nextDouble()))
            } catch (e: Exception) {
                fail(id, "unknown")
                return
            }
        }
    }

    private suspend fun parkUntilNetworkConfirmed(id: Long) {
        update(id) {
            it.copy(status = DownloadStatus.WAITING_NETWORK, speedBps = 0, activeConnections = 0).withEvent(DownloadEvent.NETWORK_LOST)
        }
        markDirty()
        withTimeoutOrNull(UNCONFIRMED_NETWORK_RETRY_MS) { network.linkState.first { it.validated } }
        update(id) { if (it.status == DownloadStatus.WAITING_NETWORK && it.holdReason == null) it.copy(status = DownloadStatus.QUEUED) else it }
    }

    /** Throws away what was downloaded so far so the next attempt starts from byte 0. */
    private fun discardPartial(id: Long) {
        val ref = get(id)?.targetRef
        if (ref != null) runCatching { saver.delete(ref) }
        metaFile(id).delete()
        update(id) { it.copy(targetRef = null, downloadedBytes = 0, validator = null) }
        markDirty()
    }

    /** The diagnostic metadata for an HTTP failure: failing stage and host only, never the full URL. */
    private fun diagnosticsFor(e: SegmentedDownloader.HttpStatusException): DownloadDiagnostics =
        DownloadDiagnostics(
            stage = e.stage,
            host = hostOfUrl(e.requestUrl),
            httpCode = e.code,
            // D18: record that third-party-cookie blocking was on for a 403/401, so the failure
            // hint can say the setting may be the cause. No behaviour change to the setting.
            thirdPartyCookiesBlocked = settings.settings.value.blockThirdPartyCookies &&
                (e.code == 401 || e.code == 403),
        )

    /** The file this download writes into; created on first use and remembered so a resume reuses it. */
    private fun openTarget(id: Long): DownloadTarget {
        try {
            val item = get(id) ?: throw IOException("Download was removed")
            val existing = item.targetRef
            if (existing != null) {
                try {
                    return saver.open(existing)
                } catch (e: IOException) {
                    // The user deleted the half-written file: start again with a fresh one.
                    metaFile(id).delete()
                    update(id) { it.copy(targetRef = null, downloadedBytes = 0) }
                }
            }
            val s = settings.settings.value
            // D30: the effective name in the destination is decided and
            // the target is created under one lock, so concurrent
            // downloads of the same name serialize here and the stored
            // name is the name the file actually gets. The effective
            // name is written back to the item before the download
            // proceeds, so a later restart sees the same name.
            val created = synchronized(destinationLock) {
                val effective = saver.effectiveName(item.fileName, item.category, s.folderPerType, s.saveFolderUri)
                if (effective != item.fileName) {
                    update(id) { it.copy(fileName = effective) }
                }
                saver.create(effective, item.mimeType, item.category, s.folderPerType, s.saveFolderUri)
            }
            val fallbackReason = saver.consumeFallbackReason()
            update(id) {
                val base = it.copy(targetRef = created.ref, savedPath = created.displayPath)
                if (fallbackReason != null) base.withEvent(DownloadEvent.SAVE_FOLDER_FALLBACK, fallbackReason) else base
            }
            // Written down at once: after a kill the half-written file must still belong to its download.
            persistNow()
            return saver.open(created.ref)
        } catch (e: IOException) {
            throw StorageException(e)
        }
    }

    /** The download's request context plus the headers the video-page reader said its server needs. */
    private fun contextWithHeaders(item: DownloadItem): RequestContext? {
        val base = contextFor(item)
        if (item.headers.isEmpty() || item.isPrivate) return base
        val hosts = listOfNotNull(item.url, item.audioUrl).mapNotNull { it.toHttpUrlOrNull()?.host }.toSet()
        return (base ?: RequestContext(pageUrl = item.referer, userAgent = null))
            .copy(extraHeaders = item.headers, extraHeaderHosts = hosts)
    }

    private suspend fun transfer(id: Long) {
        val initial = get(id) ?: return
        // A playlist entry is added as a page: pick its file now, then go on as for any other download.
        val start = if (initial.resolveLater) {
            val picked = try {
                resolvePage?.invoke(initial.url, initial.isPrivate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (picked == null) {
                fail(id, "stream")
                return
            }
            update(id) {
                it.copy(
                    url = picked.url,
                    audioUrl = picked.audioUrl,
                    isStream = picked.isStream,
                    totalBytes = picked.sizeBytes,
                    referer = picked.referer ?: it.url,
                    headers = picked.headers,
                    resolveLater = false,
                )
            }
            persistNow()
            get(id) ?: return
        } else {
            initial
        }
        val meta = metaFile(id)

        // The "already assembled" shortcut (D25): length alone is not
        // trusted. The file must also have no resume data, a validator
        // recorded from an earlier probe, and that validator must still
        // match what the server answers today (a cheap re-probe). On any
        // doubt the download runs normally instead of being marked
        // complete. HLS items never take this shortcut: their completion
        // is proven by the segment loop's final validation instead.
        val assembled = !start.isStream && start.targetRef != null && start.totalBytes > 0 &&
            start.downloadedBytes == start.totalBytes && !meta.exists() && saver.length(start.targetRef) == start.totalBytes &&
            start.validator != null && assembledVerified(start)
        if (!assembled) {
            // Free-space preflight (D26): when the total is known and the
            // destination volume reports its usable space, refuse before
            // any network traffic rather than failing part-way. Unknown
            // space (MediaStore/SAF volumes) skips the check, never blocks.
            // A paired download holds two temp legs plus the merged file
            // at once, so it needs roughly twice its combined total.
            val isPaired = start.audioUrl != null && start.mergeContainer != null
            val requiredBytes = if (isPaired && start.totalBytes > 0) start.totalBytes * 3 else start.totalBytes
            if (requiredBytes > 0) {
                val free = runCatching { withContext(Io.dispatcher) { saver.freeSpaceBytes(settings.settings.value.saveFolderUri) } }.getOrNull() ?: -1
                if (free >= 0 && free < requiredBytes + FREE_SPACE_MARGIN_BYTES) {
                    fail(id, "storage")
                    return
                }
            }
            val limiter = itemLimiters.getOrPut(id) { RateLimiter(start.speedLimitBps) }
            val limiters = listOf(globalLimiter, limiter)
            val context = contextWithHeaders(start)
            val meter = SpeedMeter()
            val publishedAt = AtomicLong(0)
            val report = { done: Long, total: Long, connections: Int ->
                val now = SystemClock.elapsedRealtime()
                val last = publishedAt.get()
                if (now - last >= PUBLISH_INTERVAL_MS && publishedAt.compareAndSet(last, now)) {
                    val speed = synchronized(meter) { meter.update(done, now) }
                    update(id) {
                        if (it.status != DownloadStatus.DOWNLOADING) {
                            it
                        } else {
                            it.copy(
                                downloadedBytes = done,
                                totalBytes = if (total > 0) total else it.totalBytes,
                                speedBps = speed,
                                activeConnections = connections,
                            )
                        }
                    }
                }
            }
            if (start.toMp3 || start.isTrimmed || (start.audioUrl != null && !isPaired)) {
                val joinedBytes = downloadAndJoin(start, limiters, context, report)
                update(id) {
                    it.copy(totalBytes = joinedBytes, downloadedBytes = joinedBytes, resumable = true, speedBps = 0, activeConnections = 0)
                }
            } else if (start.isStream && isDashKey(start.sourceKey)) {
                downloadDash(id, start, limiters, context, report)
            } else if (start.isStream && start.fileName.endsWith(".ts", ignoreCase = true)) {
                downloadHlsAsMp4(id, start, meta, limiters, context, report)
            } else if (start.isStream) {
                val result = hls.download(
                    HlsDownloader.Params(
                        playlistUrl = start.url,
                        target = { openTarget(id) },
                        meta = meta,
                        connections = connectionsFor(start.connections),
                        limiters = limiters,
                        context = context,
                        preferredVariantUrl = start.url,
                    ),
                    report,
                )
                // D29: when the bytes prove a different container than
                // the name claims, correct the name (and the target)
                // before finish, best-effort — a refused rename keeps
                // the old name rather than failing the download.
                correctHlsExtension(id, result.observedExtension)
                update(id) {
                    it.copy(totalBytes = result.totalBytes, downloadedBytes = result.totalBytes, resumable = true, speedBps = 0, activeConnections = 0)
                }
            } else if (isPaired) {
                downloadPaired(id, start, limiters, context, report)
            } else {
                val result = downloader.download(
                    SegmentedDownloader.Params(
                        url = start.url,
                        target = { openTarget(id) },
                        meta = meta,
                        connections = connectionsFor(start.connections),
                        validator = start.validator,
                        limiters = limiters,
                        context = context,
                    ),
                    report,
                )
                update(id) {
                    it.copy(
                        totalBytes = result.totalBytes,
                        downloadedBytes = result.totalBytes,
                        resumable = result.resumable,
                        validator = result.validator ?: it.validator,
                        speedBps = 0,
                        activeConnections = 0,
                    )
                }
            }
        }

        updateRunning(id) { it.copy(status = DownloadStatus.SAVING, speedBps = 0, activeConnections = 0) }
        currentCoroutineContext().ensureActive()
        val current = get(id) ?: return
        if (current.status != DownloadStatus.SAVING) return
        val ref = current.targetRef ?: throw StorageException(IOException("No target file"))
        // A file whose size does not match what was downloaded is never presented as finished.
        val onDisk = withContext(Io.dispatcher) { saver.length(ref) }
        if (!isCompleteOnDisk(current.totalBytes, onDisk)) {
            discardPartial(id)
            fail(id, "incomplete")
            return
        }
        // Publishing the file and recording it as complete happen together, even if a pause lands now.
        withContext(NonCancellable) {
            val saved = try {
                withContext(Io.dispatcher) { saver.finish(ref, current.fileName, current.mimeType) }
            } catch (e: IOException) {
                throw StorageException(e)
            }
            meta.delete()
            update(id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    fileName = saved.fileName ?: it.fileName,
                    targetRef = null,
                    headers = emptyMap(),
                    savedUri = saved.uri,
                    savedPath = saved.displayPath,
                    errorCode = null,
                    holdReason = null,
                    diagnostics = null,
                ).withEvent(DownloadEvent.COMPLETED)
            }
            persistNow()
            get(id)?.let { notifier.completed(it) }
        }
    }

    /**
     * Downloads the picture file and the sound file one after the other, joins them with
     * [TrackMerger], and writes the result into the download's own target. Each step leaves a
     * marker file, so a pause, a kill or a lost network resumes from the step it reached.
     * Returns the size of the joined file.
     */
    private suspend fun downloadAndJoin(
        start: DownloadItem,
        limiters: List<RateLimiter>,
        context: RequestContext?,
        report: (Long, Long, Int) -> Unit,
    ): Long {
        val id = start.id
        val audioUrl: String? = start.audioUrl ?: if (start.toMp3) start.url else null
        val videoPart = File(metaDir, "$id.vpart")
        val audioPart = File(metaDir, "$id.apart")
        val joined = File(metaDir, "$id.joined.mp4")
        val joinedMark = File(metaDir, "$id.joined.ok")
        val total = if (start.totalBytes > 0) start.totalBytes else -1L

        suspend fun fetch(url: String, part: File, tag: String, offset: Long): Long {
            val mark = File(metaDir, "$id.$tag.ok")
            if (mark.exists() && part.isFile) return part.length()
            val result = downloader.download(
                SegmentedDownloader.Params(
                    url = url,
                    target = { fileTarget(part) },
                    meta = File(metaDir, "$id.${tag}state"),
                    connections = connectionsFor(start.connections),
                    limiters = limiters,
                    context = context,
                ),
            ) { done, _, connections -> report(offset + done, total, connections) }
            mark.writeText("1")
            return result.totalBytes
        }

        if (!joinedMark.exists() || !joined.isFile) {
            val videoBytes = if (start.toMp3) 0L else fetch(start.url, videoPart, "v", 0)
            if (audioUrl != null) fetch(audioUrl, audioPart, "a", videoBytes)
            update(id) { if (it.status == DownloadStatus.DOWNLOADING) it.copy(status = DownloadStatus.SAVING, speedBps = 0, activeConnections = 0) else it }
            try {
                if (start.toMp3) {
                    FfmpegTool.toMp3(audioPart, joined)
                } else if (audioUrl == null) {
                    // Whole file only needs cutting: no sound file to join.
                    withContext(Io.dispatcher) { videoPart.copyTo(joined, overwrite = true) }
                } else if (TrackMerger.canJoinNatively(videoPart, audioPart)) {
                    withContext(Io.dispatcher) {
                        TrackMerger.merge(videoPart, audioPart, joined) { isActive }
                    }
                } else {
                    val container = if (start.fileName.endsWith(".webm", ignoreCase = true)) FfmpegTool.Container.WEBM else FfmpegTool.Container.MP4
                    FfmpegTool.join(videoPart, audioPart, joined, container)
                }
            } catch (e: MergeException) {
                // A pause or removal stops the join on purpose: that is not a failure.
                currentCoroutineContext().ensureActive()
                throw e
            }
            if (start.isTrimmed) {
                val ext = start.fileName.substringAfterLast('.', "mp4")
                val cut = File(metaDir, "$id.cut.$ext")
                try {
                    FfmpegTool.trim(joined, cut, start.trimStartMs, start.trimEndMs)
                } catch (e: MergeException) {
                    currentCoroutineContext().ensureActive()
                    throw e
                }
                withContext(Io.dispatcher) { cut.copyTo(joined, overwrite = true) }
                cut.delete()
            }
            joinedMark.writeText("1")
            File(metaDir, "$id.v.ok").delete()
            File(metaDir, "$id.a.ok").delete()
            videoPart.delete()
            audioPart.delete()
        }

        val size = joined.length()
        try {
            withContext(Io.dispatcher) {
                openTarget(id).use { target ->
                    target.setLength(0)
                    joined.inputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        var position = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            target.write(buf, n, position)
                            position += n
                        }
                    }
                    target.sync()
                }
            }
        } catch (e: IOException) {
            if (e is StorageException) throw e
            throw StorageException(e)
        }
        joined.delete()
        joinedMark.delete()
        return size
    }

    /**
     * A DASH presentation: the picture and sound tracks are fetched into the download's work folder,
     * joined by ffmpeg without re-encoding, and the result is copied into the download's file. A
     * failed join keeps the tracks, so a retry does not download them again.
     */
    private suspend fun downloadDash(
        id: Long,
        start: DownloadItem,
        limiters: List<RateLimiter>,
        context: RequestContext?,
        report: (Long, Long, Int) -> Unit,
    ) {
        val workDir = mergeWorkDir(id)
        val tracks = dash.download(
            DashDownloader.Params(
                manifestUrl = start.url,
                key = start.sourceKey.orEmpty(),
                workDir = workDir,
                connections = connectionsFor(start.connections),
                limiters = limiters,
                context = context,
            ),
            report,
        )
        updateRunning(id) { it.copy(status = DownloadStatus.SAVING, speedBps = 0, activeConnections = 0) }
        val webm = start.fileName.endsWith(".webm", ignoreCase = true)
        val container = if (webm) FfmpegTool.Container.WEBM else FfmpegTool.Container.MP4
        val joined = File(workDir, "joined." + container.format)
        val video = tracks.video
        val audio = tracks.audio
        // Android's own muxer first (H.264/AAC, no extra library); ffmpeg for everything else (VP9, WebM …).
        val single = if (video != null && audio != null) null else (video ?: audio ?: throw MergeException("No tracks"))
        val nativeDone = withContext(Io.dispatcher) {
            try {
                when {
                    video != null && audio != null && !webm && TrackMerger.canJoinNatively(video, audio) ->
                        TrackMerger.merge(video, audio, joined) { isActive }
                    single != null && !webm && TrackMerger.canRemuxNatively(single) ->
                        TrackMerger.remux(single, joined) { isActive }
                    else -> return@withContext false
                }
                true
            } catch (e: MergeException) {
                joined.delete()
                false
            }
        }
        currentCoroutineContext().ensureActive()
        if (!nativeDone) {
            if (video != null && audio != null) {
                FfmpegTool.join(video, audio, joined, container)
            } else {
                FfmpegTool.copy(single!!, joined, container)
            }
        }
        val size = joined.length()
        try {
            withContext(Io.dispatcher) {
                openTarget(id).use { target ->
                    target.setLength(0)
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var offset = 0L
                    joined.inputStream().use { input ->
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            target.write(buffer, read, offset)
                            offset += read
                        }
                    }
                    target.sync()
                }
            }
        } catch (e: IOException) {
            throw StorageException(e)
        }
        workDir.deleteRecursively()
        update(id) { it.copy(totalBytes = size, downloadedBytes = size, resumable = true, speedBps = 0, activeConnections = 0) }
    }

    /**
     * A stream saved as `.ts` is wrapped into an `.mp4` after the download: the pieces go to a work
     * file, ffmpeg copies them into MP4 (no re-encoding, so it takes seconds), and the MP4 becomes
     * the saved file. When ffmpeg cannot do it, the `.ts` is kept and the failure is recorded.
     */
    private suspend fun downloadHlsAsMp4(
        id: Long,
        start: DownloadItem,
        meta: File,
        limiters: List<RateLimiter>,
        context: RequestContext?,
        report: (Long, Long, Int) -> Unit,
    ) {
        val tsFile = File(metaDir, "$id.hls.ts")
        val mp4File = File(metaDir, "$id.hls.mp4")
        val result = hls.download(
            HlsDownloader.Params(
                playlistUrl = start.url,
                target = { fileTarget(tsFile) },
                meta = meta,
                connections = connectionsFor(start.connections),
                limiters = limiters,
                context = context,
                preferredVariantUrl = start.url,
            ),
            report,
        )
        var source = tsFile
        var remuxed = false
        try {
            val native = withContext(Io.dispatcher) {
                try {
                    TrackMerger.canRemuxNatively(tsFile) && run {
                        TrackMerger.remux(tsFile, mp4File) { isActive }
                        true
                    }
                } catch (e: MergeException) {
                    mp4File.delete()
                    false
                }
            }
            currentCoroutineContext().ensureActive()
            if (!native) FfmpegTool.remuxToMp4(tsFile, mp4File)
            source = mp4File
            remuxed = true
        } catch (e: Throwable) {
            // A pause or removal stops ffmpeg on purpose: that is not a failure. Anything else
            // (ffmpeg refused the streams, library missing) keeps the .ts.
            if (e is kotlinx.coroutines.CancellationException) throw e
            currentCoroutineContext().ensureActive()
            mp4File.delete()
        }
        if (remuxed) {
            val others = _items.value.filter { it.id != id }.map { it.fileName }.toSet()
            val name = uniqueFileName(
                prepareEditedName(start.fileName, "mp4", others, fallbackName = start.fileName),
                others,
                ignoreCase = true,
            )
            update(id) { it.copy(fileName = name, mimeType = "video/mp4") }
        } else {
            update(id) { it.withEvent(DownloadEvent.REMUX_FAILED) }
        }
        val size = source.length()
        try {
            withContext(Io.dispatcher) {
                openTarget(id).use { target ->
                    target.setLength(0)
                    source.inputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        var position = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            target.write(buf, n, position)
                            position += n
                        }
                    }
                    target.sync()
                }
            }
        } catch (e: IOException) {
            if (e is StorageException) throw e
            throw StorageException(e)
        }
        tsFile.delete()
        mp4File.delete()
        update(id) {
            it.copy(totalBytes = size, downloadedBytes = size, resumable = true, speedBps = 0, activeConnections = 0)
        }
    }

    private fun fileTarget(file: File): DownloadTarget = com.deeper.download.engine.FileTarget.open(file)

    /** Removes the pieces of a joined download (picture, sound, joined file, markers, resume data). */
    private fun deleteJoinFiles(id: Long) {
        metaDir.listFiles { f -> f.name.startsWith("$id.") }?.forEach { runCatching { it.delete() } }
    }

    /**
     * Downloads a paired YouTube item: the video leg, then the audio
     * leg, sequentially (DL parity — parallelism exists only within
     * each leg), each through the unchanged [SegmentedDownloader] with
     * its own `.meta` resume file and its own temp file in the merge
     * work directory, then merges the legs with [trackMuxer], verifies
     * the merged output, and copies it into the destination target
     * opened by [openTarget] (the merged file is never written
     * directly into the MediaStore/SAF destination: the muxer needs a
     * plain file path). Temp files are deleted only after the copy, so
     * a failure or cancellation keeps resumable legs for a retry.
     *
     * The two legs share one combined progress total (video + audio
     * when both totals are known, else the item's estimated total).
     * Cancellation stops the legs and the merge. A merge failure
     * throws [MergeException] (the caller maps it to `merge`); an HTTP
     * failure in either leg propagates exactly like a single-file
     * failure, including the 403/410 fresh-resolution path in [run].
     *
     * Throughput note: YouTube Range behaviour for separate
     * `googlevideo.com` URLs is unverified on a real device. The
     * downloader discovers Range support per URL at probe time and
     * falls back to a single connection when the server ignores
     * ranges; no chunking change is made here, and no throughput claim
     * is made. Chunking is deliberately untouched.
     */
    private suspend fun downloadPaired(
        id: Long,
        start: DownloadItem,
        limiters: List<RateLimiter>,
        context: RequestContext?,
        report: (Long, Long, Int) -> Unit,
    ) {
        val audioUrl = start.audioUrl ?: throw MergeException("Paired download has no audio URL")
        val container = start.mergeContainer ?: throw MergeException("Paired download has no merge container")
        val legDir = mergeWorkDir(id)
        val videoTemp = File(legDir, "video.tmp")
        val audioTemp = File(legDir, "audio.tmp")
        val mergedTemp = File(legDir, "merged.$container")
        val videoMeta = File(legDir, "video.meta")
        val audioMeta = File(legDir, "audio.meta")

        var videoTotal = -1L
        var audioTotal = -1L
        fun combinedTotal(): Long =
            if (videoTotal > 0 && audioTotal > 0) videoTotal + audioTotal
            else if (start.totalBytes > 0) start.totalBytes else -1L

        val videoResult = downloader.download(
            SegmentedDownloader.Params(
                url = start.url,
                target = { FileTarget.open(videoTemp) },
                meta = videoMeta,
                connections = connectionsFor(start.connections),
                validator = start.validator,
                limiters = limiters,
                context = context,
            ),
        ) { done, total, connections ->
            if (total > 0) videoTotal = total
            report(done, combinedTotal(), connections)
        }
        val audioResult = downloader.download(
            SegmentedDownloader.Params(
                url = audioUrl,
                target = { FileTarget.open(audioTemp) },
                meta = audioMeta,
                connections = connectionsFor(start.connections),
                validator = null,
                limiters = limiters,
                context = context,
            ),
        ) { done, total, connections ->
            if (total > 0) audioTotal = total
            val videoDone = if (videoTotal > 0) videoTotal else 0L
            report(videoDone + done, combinedTotal(), connections)
        }
        val combined = combinedTotal()
        update(id) {
            it.copy(
                totalBytes = if (combined > 0) combined else it.totalBytes,
                downloadedBytes = if (combined > 0) combined else it.downloadedBytes,
                resumable = videoResult.resumable && audioResult.resumable,
                validator = videoResult.validator ?: it.validator,
                speedBps = 0,
                activeConnections = 0,
            )
        }

        // No MERGING status: the merge runs under SAVING with the
        // stage recorded in diagnostics, like every other save-stage
        // step. Pausing during SAVING cancels the job; a resume
        // re-runs the legs (resumed from their own meta files) and
        // the merge.
        updateRunning(id) {
            it.copy(
                status = DownloadStatus.SAVING,
                speedBps = 0,
                activeConnections = 0,
                diagnostics = DownloadDiagnostics(stage = "merge", host = hostOfUrl(start.url)),
            )
        }
        val cancelSignal = CancellationSignal()
        try {
            trackMuxer.merge(videoTemp, audioTemp, mergedTemp, { }, cancelSignal)
        } catch (e: CancellationException) {
            throw e
        }
        // The item carries no duration, so verification checks
        // existence, size and tracks only; the muxer itself already
        // capped samples at the shorter stream duration.
        if (!verifyMergedOutput(mergedTemp, expectedDurationMs = -1)) {
            runCatching { mergedTemp.delete() }
            throw MergeException("Merged output failed verification")
        }
        // Copy the verified merge into the destination target, then
        // delete the temps. The copy is the commit point: nothing is
        // deleted before it succeeds.
        val target = openTarget(id)
        try {
            target.use { out ->
                out.setLength(mergedTemp.length())
                java.io.FileInputStream(mergedTemp).use { input ->
                    val buf = ByteArray(MERGE_COPY_BUFFER_SIZE)
                    var pos = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, n, pos)
                        pos += n
                    }
                }
                out.sync()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw StorageException(e)
        }
        val mergedBytes = mergedTemp.length()
        update(id) { it.copy(totalBytes = mergedBytes, downloadedBytes = mergedBytes) }
        runCatching { videoTemp.delete() }
        runCatching { audioTemp.delete() }
        runCatching { mergedTemp.delete() }
        runCatching { videoMeta.delete() }
        runCatching { audioMeta.delete() }
        runCatching { legDir.delete() }
    }

    /** The merge work directory for one download (created on first use). Temp legs live here, never in the destination folder. */
    private fun mergeWorkDir(id: Long): File {
        val base = mergeTempDir ?: File(metaDir, "merge_tmp")
        val dir = File(base, id.toString())
        dir.mkdirs()
        return dir
    }

    /** Deletes one download's paired-leg temp files and resume data (used when fresh URLs invalidate the legs). */
    private fun deleteLegTemps(id: Long) {
        runCatching {
            val base = mergeTempDir ?: File(metaDir, "merge_tmp")
            File(base, id.toString()).deleteRecursively()
        }
    }

    /**
     * Re-probes the server for an assembled-shortcut candidate and
     * requires the total and the recorded validator to match (D25).
     * Any probe failure means "doubt": false, so the download runs
     * normally and fails with its own error instead of auto-completing.
     */
    private suspend fun assembledVerified(item: DownloadItem): Boolean {
        val probe = runCatching {
            downloader.probeInfo(
                SegmentedDownloader.Params(
                    url = item.url,
                    target = { openTarget(item.id) },
                    meta = metaFile(item.id),
                    connections = item.connections,
                    validator = item.validator,
                    context = contextWithHeaders(item),
                ),
            )
        }.getOrNull() ?: return false
        return probe.total == item.totalBytes && probe.validator == item.validator
    }

    /**
     * Corrects an HLS item's name when the observed container disagrees
     * with it (D29): the target is renamed in place and the item follows,
     * before `finish` runs. Any failure keeps the old name.
     */
    private suspend fun correctHlsExtension(id: Long, observedExtension: String?) {
        val observed = observedExtension ?: return
        val current = get(id) ?: return
        if (extensionOfFileName(current.fileName).equals(observed, ignoreCase = true)) return
        val others = _items.value.filter { it.id != id }.map { it.fileName }.toSet()
        val corrected = uniqueFileName(
            prepareEditedName(current.fileName, observed, others, fallbackName = current.fileName),
            others,
            ignoreCase = true,
        )
        if (corrected == current.fileName) return
        val ref = current.targetRef ?: return
        val newRef = runCatching { withContext(Io.dispatcher) { saver.renameTarget(ref, corrected) } }.getOrNull() ?: return
        update(id) { it.copy(fileName = corrected, targetRef = newRef) }
        persistNow()
    }

    /** Start-up cleanup (D32): orphaned resume data and half-written files from a previous run. Runs on an I/O thread; never throws. */
    private fun cleanupOrphans(items: List<DownloadItem>, startedAt: Long) {
        val liveIds = items.map { it.id }.toSet()
        runCatching {
            val files = metaDir.listFiles()?.toList().orEmpty()
            val orphanNames = orphanMetaFiles(files.map { it.name }, liveIds)
            val now = System.currentTimeMillis()
            files.filter { file ->
                file.name in orphanNames ||
                    (file.name.endsWith(".meta.tmp") && now - file.lastModified() > ORPHAN_TMP_AGE_MS)
            }.forEach { file -> runCatching { file.delete() } }
            // Work files ("<id>.vpart", "<id>.hls.ts", markers …) whose download is gone.
            orphanWorkFiles(files.map { it.name }, liveIds, startedAt)
                .forEach { name -> runCatching { File(metaDir, name).delete() } }
            // Work folders of removed paired and DASH downloads.
            val workBase = mergeTempDir ?: File(metaDir, "merge_tmp")
            workBase.listFiles()?.filter { dir ->
                val id = dir.name.toLongOrNull()
                dir.isDirectory && id != null && id !in liveIds && id <= startedAt
            }?.forEach { dir -> runCatching { dir.deleteRecursively() } }
        }
        val keepRefs = items.mapNotNull { it.targetRef }.toSet()
        val keepNames = items.map { it.fileName }.toSet()
        runCatching { saver.deleteStalePendingEntries(keepRefs) }
        runCatching { saver.deleteOrphanedParts(keepNames, keepRefs) }
    }

    private fun fail(id: Long, code: String, diagnostics: DownloadDiagnostics? = null) {
        var applied = false
        // Only a download that is still running can fail: a late error from a job that was just
        // paused, parked or re-queued must not overwrite that newer state.
        update(id) {
            applied = it.isRunning
            if (!it.isRunning) {
                it
            } else {
                it.copy(status = DownloadStatus.FAILED, errorCode = code, speedBps = 0, activeConnections = 0, diagnostics = diagnostics)
                    .withEvent(DownloadEvent.FAILED, code)
            }
        }
        if (!applied) return
        persistNow()
        get(id)?.let { notifier.failed(it) }
    }

    // ---- Helpers ----

    private fun update(id: Long, change: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) change(it) else it } }
        markDirty()
    }

    /** [update] that only applies while the download is running (not paused, parked or finished meanwhile). */
    private fun updateRunning(id: Long, change: (DownloadItem) -> DownloadItem) {
        update(id) { if (it.isRunning) change(it) else it }
    }

    private fun persistSoon() {
        scope.launch(Io.dispatcher) { persistNow() }
    }

    private fun markDirty() {
        dirty.trySend(Unit)
    }

    /**
     * Writes the list to disk right now. Used for terminal transitions (completed, failed,
     * removed) so a kill inside the throttle window cannot roll them back; progress still goes
     * through the throttled loop. The snapshot is read inside the lock, so a slower save can
     * never overwrite a newer one with older state.
     */
    private fun persistNow() {
        synchronized(saveLock) { runCatching { store.save(_items.value) } }
    }

    private fun nextId(): Long {
        while (true) {
            val prev = lastId.get()
            val next = maxOf(System.currentTimeMillis(), prev + 1)
            if (lastId.compareAndSet(prev, next)) return next
        }
    }

    private fun metaFile(id: Long) = File(metaDir, "$id.meta")

    /** After a restart nothing is really running, so unfinished work goes back to the queue. */
    private fun restore(item: DownloadItem): DownloadItem = when (item.status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK ->
            item.copy(status = DownloadStatus.QUEUED, speedBps = 0, activeConnections = 0)
        else -> item.copy(speedBps = 0, activeConnections = 0)
    }


    private suspend fun sampleSpeed(running: Boolean) {
        if (!running) {
            if (_speedHistory.value.any { it > 0 }) pushSpeed(0)
            return
        }
        while (true) {
            pushSpeed(_items.value.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.speedBps })
            delay(1000)
        }
    }

    private fun pushSpeed(value: Long) {
        _speedHistory.update { (it + value).takeLast(HISTORY_SIZE) }
    }

    companion object {
        const val HISTORY_SIZE = 60
        private const val MAX_AUTO_RETRIES = 5
        private const val COPY_BUFFER_BYTES = 256 * 1024

        /** How long a download waits for Android to confirm the network before it tries anyway. */
        private const val UNCONFIRMED_NETWORK_RETRY_MS = 60_000L
        private const val PUBLISH_INTERVAL_MS = 400L
        private const val SAVE_INTERVAL_MS = 2000L
        /** Headroom the free-space preflight requires beyond the download's own size (D26). */
        const val FREE_SPACE_MARGIN_BYTES = 1_048_576L

        /** A `.meta.tmp` file younger than this may belong to a download that just started; only older ones are orphans (D32). */
        const val ORPHAN_TMP_AGE_MS = 60_000L

        /** Buffer for copying a verified merged file into its destination target. */
        const val MERGE_COPY_BUFFER_SIZE = 1024 * 1024
    }
}

/** True when two URLs name the same media: same host and same path, ignoring the query (which is the part a refresh renews) (D24). */
internal fun sameMediaKey(oldUrl: String, newUrl: String): Boolean {
    val old = runCatching { java.net.URI(oldUrl) }.getOrNull() ?: return false
    val new = runCatching { java.net.URI(newUrl) }.getOrNull() ?: return false
    val oldHost = old.host?.lowercase() ?: return false
    return oldHost == new.host?.lowercase() && (old.rawPath ?: "") == (new.rawPath ?: "")
}

/**
 * True when an I/O failure means the disk is full (D26), decided by
 * error *kind* first: an `ErrnoException` in the cause chain with
 * errno `ENOSPC` (28) or `EDQUOT` (122). The message-text check is
 * kept only as a fallback for filesystems that surface no errno.
 */
internal fun isNoSpaceError(e: IOException): Boolean {
    var current: Throwable? = e
    while (current != null) {
        if (current.javaClass.simpleName == "ErrnoException") {
            val errno = runCatching {
                current.javaClass.getDeclaredField("errno").apply { isAccessible = true }.getInt(current)
            }.getOrNull()
            if (errno == 28 || errno == 122) return true
        }
        if (current is java.nio.file.FileSystemException) {
            if (current.reason?.contains("No space", ignoreCase = true) == true) return true
        }
        current = current.cause
    }
    val text = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
    return text.contains("ENOSPC") || text.contains("No space left", ignoreCase = true)
}

/** The distinct error code for a TLS, DNS, or timeout failure anywhere in the cause chain, or null (D23). */
internal fun tlsDnsTimeoutCode(e: IOException): String? {
    var current: Throwable? = e
    while (current != null) {
        when (current) {
            is javax.net.ssl.SSLException -> return "tls"
            is java.net.UnknownHostException -> return "dns"
            is java.net.SocketTimeoutException -> return "timeout"
        }
        current = current.cause
    }
    return null
}

/** The extension-like suffix of a file name (1–5 letters/digits after the last dot), or "" when there is none. */
internal fun extensionOfFileName(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return ""
    val suffix = name.substring(dot + 1)
    return if (suffix.length in 1..5 && suffix.all { it.isLetterOrDigit() }) suffix else ""
}

/**
 * The stored name for one `add` (D28): the candidate name sanitized by
 * the one rule, with a single-candidate override sanitized and given
 * the candidate's correct extension (or the override's own extension
 * when the candidate has none), uniquified case-insensitively against
 * [taken] — the names already stored plus names allocated earlier in
 * the same `add` call, so concurrent same-name adds stay distinct.
 */
internal fun addFileName(candidateName: String, nameOverride: String?, taken: Set<String>): String {
    val fallback = sanitizedCandidateName(candidateName)
    val override = nameOverride?.takeIf { it.isNotBlank() }
        ?: return uniqueFileName(fallback, taken, ignoreCase = true)
    val candidateExt = extensionOfFileName(fallback)
    val typedExt = extensionOfFileName(cleanFileName(override))
    val correctExt = candidateExt.ifEmpty { typedExt }
    val prepared = prepareEditedName(override, correctExt, taken, fallbackName = fallback)
    return uniqueFileName(prepared, taken, ignoreCase = true)
}

/** The queued or running download that already fetches exactly what [c] asks for, or null. */
internal fun findActiveDuplicate(items: List<DownloadItem>, c: Candidate): DownloadItem? = items.firstOrNull {
    (it.isPending || it.status == DownloadStatus.WAITING_NETWORK) &&
        it.url == c.url && it.audioUrl == c.audioUrl && it.toMp3 == c.toMp3 &&
        it.trimStartMs == c.trimStartMs && it.trimEndMs == c.trimEndMs &&
        it.isPrivate == c.isPrivate && it.sourceKey == c.sourceKey
}

/** True when the file on storage has the downloaded size. Unknown sizes (-1, or an unmeasurable provider) pass. */
internal fun isCompleteOnDisk(expectedBytes: Long, onDiskBytes: Long): Boolean =
    expectedBytes <= 0 || onDiskBytes < 0 || onDiskBytes == expectedBytes

/** True when the server's certificate was refused. Retrying cannot change that. */
internal fun isRejectedCertificate(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
    it is java.security.cert.CertificateException || it is javax.net.ssl.SSLPeerUnverifiedException
}

/**
 * Work files ("<id>.something") of downloads that no longer exist. Ids are creation times, so files
 * of downloads added after [startedAt] are never candidates.
 */
internal fun orphanWorkFiles(fileNames: List<String>, liveIds: Set<Long>, startedAt: Long): List<String> =
    fileNames.filter { name ->
        val id = name.substringBefore('.', "").toLongOrNull()
        id != null && id !in liveIds && id <= startedAt
    }

/** Ids [DownloadEngine.pauseAll] pauses (D32): everything except completed, failed, and already-paused. */
internal fun idsToPauseAll(items: List<DownloadItem>): List<Long> =
    items.filter {
        it.status != DownloadStatus.COMPLETED &&
            it.status != DownloadStatus.FAILED &&
            it.status != DownloadStatus.PAUSED
    }.map { it.id }

/** Ids [DownloadEngine.resumeAll] resumes (D32): paused *and* failed, exactly like retry. */
internal fun idsToResumeAll(items: List<DownloadItem>): List<Long> =
    items.filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }.map { it.id }

/**
 * Resume-data file names with no live download behind them (D32): a
 * `$id.meta` whose id is not in [liveIds], or a malformed name that
 * cannot be an id at all. `.meta.tmp` files are handled separately by
 * the caller (age-gated), so they are not listed here.
 */
internal fun orphanMetaFiles(fileNames: List<String>, liveIds: Set<Long>): List<String> =
    fileNames.filter { name ->
        name.endsWith(".meta") && run {
            val id = name.removeSuffix(".meta").toLongOrNull()
            id == null || id !in liveIds
        }
    }
