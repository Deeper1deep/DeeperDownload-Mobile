package com.deeper.download.torrent

import com.deeper.download.core.NetworkGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AlertListener
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TorrentRemovedAlert
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** What the screen shows for one torrent: the saved record plus the live numbers while it runs. */
data class TorrentItem(
    val record: TorrentRecord,
    /** Null when the torrent is not loaded in the session (paused, finished, or still starting). */
    val live: TorrentLive?,
    /** Smoothed download speed in bytes per second. */
    val speed: Long,
    /** Seconds left, or null when it cannot be told. */
    val etaSeconds: Long?,
    /** Bytes copied so far while the finished files are exported, otherwise 0. */
    val exportedBytes: Long,
    /** Why a live torrent is not transferring right now ([NetworkGate.OPEN] when nothing holds it). */
    val held: NetworkGate = NetworkGate.OPEN,
)

/** The answer to adding a torrent. Messages are short English text meant for a log or a fallback. */
sealed interface AddResult {
    data class Added(val record: TorrentRecord) : AddResult

    /** The same torrent is already in the list. */
    data class Duplicate(val record: TorrentRecord) : AddResult

    data class Invalid(val message: String) : AddResult
}

/**
 * Runs torrents: keeps the list, drives the torrent library (libtorrent4j), saves progress so a
 * restart continues where it stopped, and copies finished downloads to `Download/Deeper/Torrents/`.
 *
 * - Downloads go to a private work folder, `<workRoot>/<infoHash>/`. After the last piece the torrent
 *   keeps seeding from it until its share ratio reaches [TorrentProgress.SEED_RATIO]. Then it is taken
 *   out of the session, its files are exported by [TorrentExporter], and the work folder is deleted.
 *   While it seeds its phase stays DOWNLOADING (PAUSED when paused); [TorrentLive.seeding] and
 *   [TorrentLive.ratio] tell it apart, and pause and remove work as usual.
 * - Every torrent is controlled by this class only (the library's own queueing is switched off for
 *   it), so "paused" always means paused by the user.
 * - Call [start] once when the app starts and [shutdown] when the process is about to end.
 *
 * Every network transfer obeys [setNetworkGate]: while it is closed the whole session is paused and
 * peer discovery is switched off, without changing which torrents the user paused.
 *
 * The torrent session (and its native library) is created only when a torrent needs it, on a
 * background thread, so building this object is cheap and safe anywhere. If the library cannot be loaded, [startError] says so and the
 * list stays readable.
 */
class TorrentEngine(
    private val workRoot: File,
    private val store: TorrentStore,
    private val exporter: TorrentExporter,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val connectionsLimit: Int = CONNECTIONS_LIMIT,
) {
    private val lock = Any()
    private val records = LinkedHashMap<String, TorrentRecord>()
    private val lastSaved = HashMap<String, TorrentRecord>()
    private val lastSavedAt = HashMap<String, Long>()
    private val liveByHash = HashMap<String, TorrentLive>()
    private val speedByHash = HashMap<String, Long>()
    private val smoothers = HashMap<String, SpeedSmoother>()
    private val exportedBytes = ConcurrentHashMap<String, Long>()

    private val wantRunning: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val wantTorrentFile: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val exporting: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Hash -> time it was handed to the session. Readings are skipped until the session confirms it. */
    private val awaitingStart = ConcurrentHashMap<String, Long>()
    private val removalLatches = ConcurrentHashMap<String, CountDownLatch>()
    private val pendingSaves = AtomicInteger(0)

    private val startedFlag = AtomicBoolean(false)
    private val ready = CompletableDeferred<Boolean>()

    @Volatile
    private var manager: SessionManager? = null
    private val sessionLock = Any()

    @Volatile
    private var gate = NetworkGate.OPEN

    /** Whether the running session is currently allowed on the network. Guarded by [sessionLock]. */
    private var sessionOpen = true

    @Volatile
    private var stopping = false
    private var tickJob: Job? = null

    private val _items = MutableStateFlow<List<TorrentItem>>(emptyList())
    val items: StateFlow<List<TorrentItem>> = _items.asStateFlow()

    private val _startError = MutableStateFlow<String?>(null)

    /** A short reason when the torrent library could not start, otherwise null. */
    val startError: StateFlow<String?> = _startError.asStateFlow()

    // ---- life cycle ----

    /** Loads the saved list, starts the torrent session and puts unfinished torrents back. Safe to call twice. */
    fun start() {
        if (!startedFlag.compareAndSet(false, true)) return
        tickJob = scope.launch(Dispatchers.IO) {
            val ok = try {
                bringUp()
                true
            } catch (t: Throwable) {
                _startError.value = "The torrent list could not be opened: ${t.message ?: t.javaClass.simpleName}"
                false
            }
            publish()
            ready.complete(ok)
            if (!ok) return@launch
            try {
                restore()
            } catch (t: Throwable) {
                _startError.value = "Restoring the torrents failed: ${t.message ?: t.javaClass.simpleName}"
            }
            var round = 0L
            while (isActive && !stopping) {
                try {
                    tick(round)
                } catch (_: Throwable) {
                    // A bad reading must not end the loop; the next second tries again.
                }
                round++
                delay(TICK_MS)
            }
        }
    }

    /** Saves progress and stops the session. Blocks for a few seconds, so never call it on the main thread. */
    suspend fun shutdown() = withContext(Dispatchers.IO) {
        stopping = true
        tickJob?.cancel()
        val mgr = manager ?: return@withContext
        val live = synchronized(lock) { records.values.filter { it.phase.isLive }.map { it.infoHash } }
        for (hash in live) {
            val h = mgr.find(Sha1Hash.parseHex(hash)) ?: continue
            if (h.needSaveResumeData()) {
                pendingSaves.incrementAndGet()
                h.saveResumeData()
            }
        }
        val deadline = clock() + SHUTDOWN_WAIT_MS
        while (pendingSaves.get() > 0 && clock() < deadline) delay(50)
        synchronized(lock) { store.save(records.values.toList()) }
        synchronized(sessionLock) { manager = null }
        mgr.stop()
    }

    /** Called with every change of the network or the Wi-Fi-only setting. Cheap enough for any thread but the main one. */
    fun setNetworkGate(next: NetworkGate) {
        if (gate == next) return
        gate = next
        applyNetworkState()
        publish()
    }

    /** Pauses the session while the gate is closed or no torrent is running, so nothing uses the network then. */
    private fun applyNetworkState() {
        synchronized(sessionLock) {
            val mgr = manager ?: return
            val open = gate == NetworkGate.OPEN && synchronized(lock) { records.values.any { it.phase.isLive } }
            if (open == sessionOpen) return
            sessionOpen = open
            if (open) {
                mgr.applySettings(SettingsPack().apply { setEnableDht(true); setEnableLsd(true) })
                mgr.resume()
            } else {
                mgr.pause()
                mgr.applySettings(SettingsPack().apply { setEnableDht(false); setEnableLsd(false) })
            }
        }
    }

    /** The torrent session, created on first use. Null while shutting down or if the library cannot load. */
    private fun session(): SessionManager? = synchronized(sessionLock) {
        manager?.let { return it }
        if (stopping) return null
        try {
            val mgr = SessionManager()
            mgr.addListener(alertListener())
            mgr.start(SessionParams(settings()))
            // Starts closed when the network is not allowed, so nothing leaks before the first check.
            sessionOpen = gate == NetworkGate.OPEN
            if (!sessionOpen) mgr.pause()
            manager = mgr
            _startError.value = null
            mgr
        } catch (t: Throwable) {
            _startError.value = "The torrent library could not start: ${t.message ?: t.javaClass.simpleName}"
            null
        }
    }

    private fun bringUp() {
        workRoot.mkdirs()
        synchronized(lock) {
            store.load().forEach { records.putIfAbsent(it.infoHash, it) }
            records.values.forEach { lastSaved[it.infoHash] = it }
        }
    }

    private fun settings(): SettingsPack {
        val sp = SettingsPack()
        sp.setString(settings_pack.string_types.user_agent.swigValue(), USER_AGENT)
        sp.setEnableDht(gate == NetworkGate.OPEN)
        sp.setEnableLsd(gate == NetworkGate.OPEN)
        sp.connectionsLimit(connectionsLimit)
        return sp
    }

    /** Puts unfinished torrents back and finishes exports that were cut short by the last exit. */
    private fun restore() {
        val all = synchronized(lock) { records.values.toList() }
        for (r in all) {
            when {
                r.phase.resumesOnStart -> {
                    wantRunning.add(r.infoHash)
                    addToSession(r)
                }
                r.phase == TorrentPhase.EXPORTING -> launchExport(r.infoHash)
            }
        }
        // A damaged list must never lead to deleting what its unreadable entries downloaded.
        if (store.isCleanupSafe()) {
            // Read again: a torrent added while the others were being restored is not an orphan.
            val known = synchronized(lock) { records.keys.toSet() }
            store.removeOrphans(known)
            workRoot.listFiles()?.forEach { f ->
                val orphan = f.isDirectory && TorrentStore.isValidInfoHash(f.name) && synchronized(lock) { f.name !in records }
                if (orphan) f.deleteRecursively()
            }
        }
        publish()
    }

    // ---- adding ----

    /** Adds a torrent from a magnet link. The file list arrives later, from the peers. */
    suspend fun addMagnet(raw: String): AddResult = withContext(Dispatchers.IO) {
        val link = MagnetLink.parse(raw) ?: return@withContext AddResult.Invalid("This is not a valid magnet link")
        synchronized(lock) { records[link.infoHash] }?.let { return@withContext AddResult.Duplicate(it) }
        val record = TorrentRecord.fromMagnet(link, raw, clock())
        insert(record)?.let { return@withContext AddResult.Duplicate(it) }
        begin(record)
        AddResult.Added(record)
    }

    /** Adds a torrent from the bytes of a `.torrent` file. */
    suspend fun addTorrentFile(bytes: ByteArray): AddResult = withContext(Dispatchers.IO) {
        val meta = try {
            TorrentMeta.parse(bytes)
        } catch (e: TorrentFormatException) {
            return@withContext AddResult.Invalid(e.message ?: "This is not a valid torrent file")
        }
        synchronized(lock) { records[meta.infoHash] }?.let { return@withContext AddResult.Duplicate(it) }
        workRoot.mkdirs()
        if (workRoot.usableSpace < meta.totalSize) {
            return@withContext AddResult.Invalid("There is not enough free storage space")
        }
        store.saveTorrentFile(meta.infoHash, bytes)
        val record = TorrentRecord.fromTorrent(meta, clock())
        insert(record)?.let { return@withContext AddResult.Duplicate(it) }
        begin(record)
        AddResult.Added(record)
    }

    /** Adds the record unless the same torrent got there first; returns that one, or null when added. */
    private fun insert(record: TorrentRecord): TorrentRecord? {
        synchronized(lock) {
            records[record.infoHash]?.let { return it }
            records[record.infoHash] = record
            lastSaved[record.infoHash] = record
            lastSavedAt[record.infoHash] = clock()
            store.save(records.values.toList())
        }
        publish()
        return null
    }

    private fun begin(record: TorrentRecord) {
        wantRunning.add(record.infoHash)
        awaitingStart[record.infoHash] = clock()
        scope.launch(Dispatchers.IO) {
            if (ready.await()) addToSession(record)
        }
    }

    // ---- controls ----

    fun pause(infoHash: String) {
        scope.launch(Dispatchers.IO) {
            val r = recordOf(infoHash) ?: return@launch
            if (!r.phase.isLive) return@launch
            wantRunning.remove(infoHash)
            mutate(infoHash, force = true) { it.withPhase(TorrentPhase.PAUSED) }
            val h = manager?.find(Sha1Hash.parseHex(infoHash)) ?: return@launch
            h.pause()
            if (h.needSaveResumeData()) {
                pendingSaves.incrementAndGet()
                h.saveResumeData()
            }
        }
    }

    /** Pauses every running torrent (the notification action and the system's time limit). */
    fun pauseAll() {
        synchronized(lock) { records.values.filter { it.phase.isLive }.map { it.infoHash } }.forEach { pause(it) }
    }

    /** True once the saved list has been loaded. */
    suspend fun awaitLoaded(): Boolean = ready.await()

    /** Continues a paused torrent, and retries one that stopped with an error. */
    fun resume(infoHash: String) {
        scope.launch(Dispatchers.IO) {
            if (!ready.await()) return@launch
            val r = recordOf(infoHash) ?: return@launch
            when (r.phase) {
                TorrentPhase.PAUSED -> {
                    wantRunning.add(infoHash)
                    awaitingStart[infoHash] = clock()
                    val next = mutate(infoHash, force = true) { it.withPhase(TorrentPhase.DOWNLOADING) } ?: return@launch
                    val h = manager?.find(Sha1Hash.parseHex(infoHash))
                    if (h != null) {
                        h.resume()
                        awaitingStart.remove(infoHash)
                    } else {
                        addToSession(next)
                    }
                }
                TorrentPhase.ERROR -> {
                    if (canExportNow(r)) {
                        mutate(infoHash, force = true) { it.withPhase(TorrentPhase.EXPORTING) }
                        launchExport(infoHash)
                    } else {
                        wantRunning.add(infoHash)
                        awaitingStart[infoHash] = clock()
                        val next = mutate(infoHash, force = true) { it.withPhase(TorrentPhase.DOWNLOADING) } ?: return@launch
                        removeFromSession(infoHash)
                        addToSession(next)
                    }
                }
                else -> {}
            }
        }
    }

    /**
     * Removes a torrent: stops it, drops its record and always deletes its saved `.torrent` copy and
     * resume data. Only with [deleteFiles] is the downloaded content deleted too: the work folder
     * and, for a finished torrent, the exported copy in the Download folder. Without it, files that
     * were already exported are never touched. Does nothing while a torrent is being exported.
     */
    fun remove(infoHash: String, deleteFiles: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            val r = recordOf(infoHash) ?: return@launch
            if (r.phase == TorrentPhase.EXPORTING) return@launch
            wantRunning.remove(infoHash)
            wantTorrentFile.remove(infoHash)
            awaitingStart.remove(infoHash)
            removeFromSession(infoHash, deleteFiles)
            synchronized(lock) {
                records.remove(infoHash)
                lastSaved.remove(infoHash)
                lastSavedAt.remove(infoHash)
                liveByHash.remove(infoHash)
                speedByHash.remove(infoHash)
                smoothers.remove(infoHash)
                store.save(records.values.toList())
            }
            if (deleteFiles) {
                workDir(infoHash).deleteRecursively()
                runCatching { exporter.deleteExported(r) }
            }
            store.deleteFiles(infoHash)
            publish()
        }
    }

    // ---- session ----

    private fun addToSession(r: TorrentRecord) {
        val hash = r.infoHash
        val mgr = session() ?: run {
            awaitingStart.remove(hash)
            mutate(hash, force = true) { it.failed("The torrent library is not available") }
            return
        }
        // A second add of a torrent already in the session would make a duplicate.
        if (mgr.find(Sha1Hash.parseHex(hash)) != null) return
        applyNetworkState()
        val dir = workDir(hash)
        dir.mkdirs()
        awaitingStart[hash] = clock()
        try {
            val bytes = if (r.hasTorrentFile) store.readTorrentFile(hash) else null
            val magnet = r.magnet
            if (bytes != null) {
                val ti = TorrentInfo(bytes)
                val resume = store.readResumeData(hash)
                var resumeFile: File? = null
                if (resume != null) {
                    resumeFile = File(workRoot, "$hash.resume-in")
                    resumeFile.writeBytes(resume)
                }
                try {
                    mgr.download(ti, dir, resumeFile, null, null, TorrentFlags.PAUSED)
                } finally {
                    resumeFile?.delete()
                }
            } else if (magnet != null) {
                wantTorrentFile.add(hash)
                mgr.download(magnet, dir, TorrentFlags.PAUSED)
            } else {
                throw IOException("The saved torrent file is missing")
            }
        } catch (t: Throwable) {
            awaitingStart.remove(hash)
            mutate(hash, force = true) { it.failed("Could not start the torrent: ${t.message ?: t.javaClass.simpleName}") }
        }
    }

    private fun removeFromSession(infoHash: String, deleteFiles: Boolean = false) {
        val mgr = manager ?: return
        val h = mgr.find(Sha1Hash.parseHex(infoHash)) ?: return
        val latch = CountDownLatch(1)
        removalLatches[infoHash] = latch
        if (deleteFiles) mgr.remove(h, SessionHandle.DELETE_FILES) else mgr.remove(h)
        latch.await(REMOVE_WAIT_SECONDS, TimeUnit.SECONDS)
        removalLatches.remove(infoHash)
    }

    private fun alertListener() = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.ADD_TORRENT.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.SAVE_RESUME_DATA_FAILED.swig(),
            AlertType.TORRENT_REMOVED.swig(),
        )

        override fun alert(alert: Alert<*>) {
            try {
                onAlert(alert)
            } catch (_: Throwable) {
                // The alert thread must keep running whatever happens to one alert.
            }
        }
    }

    private fun onAlert(alert: Alert<*>) {
        when (alert.type()) {
            AlertType.ADD_TORRENT -> onAdded(alert as AddTorrentAlert)
            AlertType.SAVE_RESUME_DATA -> onResumeData(alert as SaveResumeDataAlert)
            AlertType.SAVE_RESUME_DATA_FAILED -> pendingSaves.updateAndGet { (it - 1).coerceAtLeast(0) }
            AlertType.TORRENT_REMOVED -> {
                val hash = (alert as TorrentRemovedAlert).infoHashes.best.toHex()
                removalLatches[hash]?.countDown()
            }
            else -> {}
        }
    }

    private fun onAdded(alert: AddTorrentAlert) {
        val h = alert.handle()
        val hash = runCatching { h.infoHash().toHex() }.getOrNull() ?: return
        awaitingStart.remove(hash)
        if (alert.error().isError) {
            mutate(hash, force = true) { it.failed("Could not add the torrent: ${alert.error().message}") }
            return
        }
        // Only this class decides when a torrent runs, so the library's own queue is switched off.
        h.unsetFlags(TorrentFlags.AUTO_MANAGED)
        if (hash in wantRunning) h.resume()
    }

    private fun onResumeData(alert: SaveResumeDataAlert) {
        pendingSaves.updateAndGet { (it - 1).coerceAtLeast(0) }
        val hash = alert.handle().infoHash().toHex()
        val phase = recordOf(hash)?.phase ?: return
        // A torrent that is being exported or removed must not get new files written for it.
        if (phase == TorrentPhase.EXPORTING || phase == TorrentPhase.COMPLETED) return
        val atp = alert.params().swig()
        store.saveResumeData(hash, Vectors.byte_vector2bytes(libtorrent.write_resume_data_buf_ex(atp)))
        if (hash in wantTorrentFile) {
            val bytes = Vectors.byte_vector2bytes(libtorrent.write_torrent_file_buf_ex(atp))
            storeMetadata(hash, bytes)
        }
    }

    /** The library hands over either a whole torrent file or just its info section; both are accepted. */
    private fun storeMetadata(hash: String, bytes: ByteArray) {
        var data = bytes
        var meta = runCatching { TorrentMeta.parse(data) }.getOrNull()
        if (meta == null) {
            data = "d4:info".toByteArray(Charsets.ISO_8859_1) + bytes + "e".toByteArray(Charsets.ISO_8859_1)
            meta = runCatching { TorrentMeta.parse(data) }.getOrNull()
        }
        if (meta == null || meta.infoHash != hash) return
        store.saveTorrentFile(hash, data)
        wantTorrentFile.remove(hash)
        mutate(hash, force = true) { it.withMetadata(meta).copy(hasTorrentFile = true) }
    }

    // ---- the once-a-second reading ----

    private fun tick(round: Long) {
        val mgr = manager ?: run {
            // No session (only an export is running): its progress still has to reach the screen.
            if (exporting.isNotEmpty()) publish()
            return
        }
        applyNetworkState()
        val now = clock()
        val live = synchronized(lock) { records.values.filter { it.phase.isLive }.toList() }
        if (live.isEmpty() && exporting.isEmpty()) return
        for (r in live) {
            val hash = r.infoHash
            val since = awaitingStart[hash]
            if (since != null && now - since < AWAIT_MS) continue
            awaitingStart.remove(hash)
            val h = mgr.find(Sha1Hash.parseHex(hash))
            if (h == null) {
                mutate(hash, force = true) { if (it.phase.isLive) it.failed("The torrent is not loaded") else it }
                continue
            }
            val st = h.status()
            val reading = reading(st, h)

            // A magnet link still needs its file list saved once the peers have sent it.
            if (st.hasMetadata() && hash in wantTorrentFile && round % META_RETRY_ROUNDS == 0L) {
                pendingSaves.incrementAndGet()
                h.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            }
            if (round % RESUME_SAVE_ROUNDS == 0L && st.hasMetadata() && h.needSaveResumeData()) {
                pendingSaves.incrementAndGet()
                h.saveResumeData()
            }

            val speed = synchronized(lock) { smoothers.getOrPut(hash) { SpeedSmoother() }.add(reading.downloadRate) }
            synchronized(lock) {
                liveByHash[hash] = reading
                speedByHash[hash] = speed
            }
            var startExport = false
            // Built from the record as it is right now: something else (the file list arriving, a pause)
            // may have changed it since the list above was taken.
            mutate(hash, publish = false) { cur ->
                if (!cur.phase.isLive) return@mutate cur
                var phase = TorrentProgress.phaseFor(cur.phase, reading)
                // Nothing can be exported before the file list is known.
                if (phase == TorrentPhase.EXPORTING && !cur.hasMetadata) phase = cur.phase
                val progressed = if (cur.hasMetadata) {
                    cur.withProgress(reading.wantedDoneBytes, cur.totalBytes)
                } else {
                    cur.withProgress(reading.wantedDoneBytes, reading.wantedBytes)
                }
                val next = if (phase == TorrentPhase.ERROR) progressed.failed(errorText(st)) else progressed.withPhase(phase)
                if (next.phase == TorrentPhase.EXPORTING) startExport = true
                next
            }
            if (startExport) launchExport(hash)
        }
        publish()
    }

    private fun reading(st: TorrentStatus, h: TorrentHandle) = TorrentLive(
        state = EngineState.fromName(st.state().name),
        paused = h.flags.and_(TorrentFlags.PAUSED).non_zero(),
        hasError = st.errorCode().isError,
        wantedBytes = st.totalWanted(),
        wantedDoneBytes = st.totalWantedDone(),
        downloadRate = st.downloadPayloadRate().toLong(),
        peers = st.numPeers(),
        seeds = st.numSeeds(),
        uploadedBytes = st.allTimeUpload(),
        downloadedBytes = st.allTimeDownload(),
        uploadRate = st.uploadPayloadRate().toLong(),
        connections = st.numConnections(),
    )

    private fun errorText(st: TorrentStatus): String {
        val code = st.errorCode()
        val message = code.message
        return if (code.value == ENOSPC || message.contains("space", ignoreCase = true)) {
            "There is not enough free storage space"
        } else {
            "The download stopped: $message"
        }
    }

    // ---- export ----

    private fun launchExport(infoHash: String) {
        if (!exporting.add(infoHash)) return
        scope.launch(Dispatchers.IO) {
            try {
                runExport(infoHash)
            } finally {
                exporting.remove(infoHash)
                exportedBytes.remove(infoHash)
                publish()
            }
        }
    }

    private fun runExport(infoHash: String) {
        val record = recordOf(infoHash) ?: return
        removeFromSession(infoHash)
        synchronized(lock) { liveByHash.remove(infoHash) }
        try {
            val shown = exporter.export(
                workDir(infoHash),
                record,
                cancelled = { stopping },
                onBytes = { exportedBytes[infoHash] = it },
            )
            workDir(infoHash).deleteRecursively()
            store.deleteFiles(infoHash)
            mutate(infoHash, force = true) {
                it.copy(
                    phase = TorrentPhase.COMPLETED,
                    completedAt = clock(),
                    doneBytes = it.totalBytes,
                    errorMessage = null,
                    exportedPath = shown,
                )
            }
        } catch (e: InterruptedIOException) {
            // The app is closing. The record stays EXPORTING, so the next start copies again.
        } catch (e: ExportException) {
            mutate(infoHash, force = true) { it.failed(e.message ?: "The files could not be copied") }
        } catch (e: Exception) {
            mutate(infoHash, force = true) { it.failed("The files could not be copied: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    /** True when every file of the record is fully on disk in the work folder. */
    private fun canExportNow(r: TorrentRecord): Boolean {
        if (!r.hasMetadata) return false
        return try {
            TorrentExportPlan.build(r).items.all { File(workDir(r.infoHash), it.sourceRelative).length() >= it.size }
        } catch (e: ExportException) {
            false
        }
    }

    // ---- records ----

    private fun workDir(infoHash: String) = File(workRoot, infoHash)

    private fun recordOf(infoHash: String): TorrentRecord? = synchronized(lock) { records[infoHash] }

    /** Changes one record, saves it when [force] is set, and updates the screen. Returns the new record, or null if gone. */
    private fun mutate(
        infoHash: String,
        force: Boolean = false,
        publish: Boolean = true,
        change: (TorrentRecord) -> TorrentRecord,
    ): TorrentRecord? {
        val next = synchronized(lock) {
            val current = records[infoHash] ?: return null
            val changed = change(current)
            commit(infoHash, changed, clock(), force)
            changed
        }
        if (publish) publish()
        return next
    }

    private fun commit(infoHash: String, next: TorrentRecord, now: Long, force: Boolean = false) {
        synchronized(lock) {
            if (!records.containsKey(infoHash)) return
            records[infoHash] = next
            val before = lastSaved[infoHash]
            val due = force || before == null || TorrentProgress.shouldSave(before, next, lastSavedAt[infoHash] ?: 0L, now)
            if (due) {
                lastSaved[infoHash] = next
                lastSavedAt[infoHash] = now
                store.save(records.values.toList())
            }
        }
    }

    private fun publish() {
        val list = synchronized(lock) {
            records.values.sortedByDescending { it.createdAt }.map { r ->
                val live = if (r.phase.isLive) liveByHash[r.infoHash] else null
                val speed = if (live != null) speedByHash[r.infoHash] ?: 0L else 0L
                TorrentItem(
                    record = r,
                    live = live,
                    speed = speed,
                    etaSeconds = live?.let { TorrentProgress.etaSeconds(it.remainingBytes, speed) },
                    exportedBytes = exportedBytes[r.infoHash] ?: 0L,
                    held = if (r.phase.isLive) gate else NetworkGate.OPEN,
                )
            }
        }
        _items.value = list
    }

    companion object {
        const val CONNECTIONS_LIMIT = 200
        const val LOW_MEMORY_CONNECTIONS_LIMIT = 80

        private const val USER_AGENT = "DeeperDownload"
        private const val TICK_MS = 1_000L
        private const val AWAIT_MS = 30_000L
        private const val SHUTDOWN_WAIT_MS = 4_000L
        private const val REMOVE_WAIT_SECONDS = 10L
        private const val RESUME_SAVE_ROUNDS = 30L
        private const val META_RETRY_ROUNDS = 5L

        /** "No space left on device" on Android and Linux. */
        private const val ENOSPC = 28
    }
}
