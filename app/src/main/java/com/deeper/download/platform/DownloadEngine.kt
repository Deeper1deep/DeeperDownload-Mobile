package com.deeper.download.platform

import android.os.SystemClock
import com.deeper.download.core.RateLimiter
import com.deeper.download.core.SpeedMeter
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.DownloadEvent
import com.deeper.download.engine.DownloadItem
import com.deeper.download.engine.DownloadStatus
import com.deeper.download.engine.DownloadStore
import com.deeper.download.engine.DownloadTarget
import com.deeper.download.engine.Http
import com.deeper.download.engine.HlsDownloader
import com.deeper.download.engine.Io
import com.deeper.download.engine.SegmentedDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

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
    /** Extra request headers for a download (cookies, referer), read each time a download starts. */
    private val headersFor: (DownloadItem) -> Map<String, String> = { emptyMap() },
    client: OkHttpClient = Http.newClient(),
) {
    private class StorageException(cause: Throwable) : IOException(cause)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val downloader = SegmentedDownloader(client)
    private val hls = HlsDownloader(client)

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val _speedHistory = MutableStateFlow<List<Long>>(emptyList())

    /** Total speed, one sample per second, newest last. */
    val speedHistory: StateFlow<List<Long>> = _speedHistory.asStateFlow()

    /** Running jobs by download id. Guarded by `this`. */
    private val jobs = HashMap<Long, Job>()
    private val itemLimiters = ConcurrentHashMap<Long, RateLimiter>()
    private val globalLimiter = RateLimiter(0)
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    private val lastId = AtomicLong(0)

    init {
        metaDir.mkdirs()
        val restored = store.load().map(::restore)
        lastId.set(restored.maxOfOrNull { it.id } ?: 0)
        _items.value = restored

        scope.launch {
            for (signal in dirty) {
                runCatching { store.save(_items.value) }
                delay(SAVE_INTERVAL_MS)
            }
        }
        scope.launch {
            settings.settings.collect { s ->
                globalLimiter.bytesPerSecond = s.globalSpeedLimitBps
                pump()
            }
        }
        scope.launch { network.online.collect { onNetwork(it) } }
        scope.launch {
            _items.map { list -> list.any { it.status == DownloadStatus.DOWNLOADING } }
                .distinctUntilChanged()
                .collectLatest { running -> sampleSpeed(running) }
        }
    }

    // ---- Public controls ----

    /** Adds files to the queue and returns their ids. */
    fun add(candidates: List<Candidate>, nameOverride: String? = null): List<Long> {
        val now = System.currentTimeMillis()
        val s = settings.settings.value
        val created = ArrayList<DownloadItem>()
        val taken = HashSet(_items.value.map { it.fileName.lowercase() })
        for (c in candidates) {
            val name = uniqueName((nameOverride?.takeIf { candidates.size == 1 && it.isNotBlank() } ?: c.fileName), taken)
            taken += name.lowercase()
            created += DownloadItem(
                id = nextId(),
                url = c.url,
                fileName = name,
                mimeType = c.mimeType,
                category = c.category,
                totalBytes = c.sizeBytes,
                downloadedBytes = 0,
                status = DownloadStatus.QUEUED,
                validator = c.validator,
                connections = s.connections,
                createdAt = now,
                isStream = c.isStream,
                referer = c.referer,
                events = listOf(DownloadEvent(now, DownloadEvent.ADDED)),
            )
        }
        _items.update { it + created }
        markDirty()
        pump()
        return created.map { it.id }
    }

    fun pause(ids: Collection<Long>) {
        ids.forEach { id ->
            update(id) {
                if (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.WAITING_NETWORK) {
                    it.copy(status = DownloadStatus.PAUSED, speedBps = 0, activeConnections = 0).withEvent(DownloadEvent.PAUSED)
                } else {
                    it
                }
            }
            cancelJob(id)
        }
        pump()
    }

    fun resume(ids: Collection<Long>) {
        ids.forEach { id ->
            update(id) {
                if (it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED) {
                    it.copy(status = DownloadStatus.QUEUED, errorCode = null)
                } else {
                    it
                }
            }
        }
        pump()
    }

    fun retry(ids: Collection<Long>) = resume(ids)

    fun pauseAll() = pause(_items.value.filter { it.status != DownloadStatus.COMPLETED && it.status != DownloadStatus.FAILED && it.status != DownloadStatus.PAUSED && it.status != DownloadStatus.SAVING }.map { it.id })

    fun resumeAll() = resume(_items.value.filter { it.status == DownloadStatus.PAUSED }.map { it.id })

    /** Stops the downloads, forgets them and deletes their partial data. The finished file is only deleted when asked. */
    fun remove(ids: Set<Long>, deleteFile: Boolean) {
        scope.launch {
            for (id in ids) {
                val item = _items.value.firstOrNull { it.id == id } ?: continue
                val job = synchronized(this@DownloadEngine) { jobs[id] }
                _items.update { list -> list.filterNot { it.id == id } }
                job?.cancelAndJoin()
                metaFile(id).delete()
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

    fun get(id: Long): DownloadItem? = _items.value.firstOrNull { it.id == id }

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
        val max = settings.settings.value.maxConcurrent
        val queued = _items.value.filter { it.status == DownloadStatus.QUEUED }.sortedBy { it.createdAt }
        for (item in queued) {
            if (max != 0 && jobs.size >= max) break
            if (jobs.containsKey(item.id)) continue
            launchJob(item)
        }
    }

    private fun launchJob(item: DownloadItem) {
        val event = if (item.downloadedBytes > 0) DownloadEvent.RESUMED else DownloadEvent.STARTED
        update(item.id) { it.copy(status = DownloadStatus.DOWNLOADING, errorCode = null).withEvent(event) }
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
        while (true) {
            try {
                transfer(id)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: SegmentedDownloader.HttpStatusException) {
                fail(id, "http:${e.code}")
                return
            } catch (e: StorageException) {
                fail(id, "storage")
                return
            } catch (e: HlsDownloader.UnsupportedStreamException) {
                fail(id, "stream")
                return
            } catch (e: IOException) {
                if (looksLikeFullDisk(e)) {
                    fail(id, "storage")
                    return
                }
                if (!network.online.value) {
                    // The network watcher already moved this download to "waiting for network".
                    return
                }
                attempt++
                if (attempt > MAX_AUTO_RETRIES) {
                    fail(id, "network")
                    return
                }
                update(id) { it.withEvent(DownloadEvent.RETRY, attempt.toString()) }
                delay(2000L * attempt)
            } catch (e: Exception) {
                fail(id, "unknown")
                return
            }
        }
    }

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
            val created = saver.create(item.fileName, item.mimeType, item.category, settings.settings.value.folderPerType)
            update(id) { it.copy(targetRef = created.ref, savedPath = created.displayPath) }
            return saver.open(created.ref)
        } catch (e: IOException) {
            throw StorageException(e)
        }
    }

    private suspend fun transfer(id: Long) {
        val start = get(id) ?: return
        val meta = metaFile(id)

        val assembled = !start.isStream && start.targetRef != null && start.totalBytes > 0 &&
            start.downloadedBytes == start.totalBytes && !meta.exists() && saver.length(start.targetRef) == start.totalBytes
        if (!assembled) {
            val limiter = itemLimiters.getOrPut(id) { RateLimiter(start.speedLimitBps) }
            val limiters = listOf(globalLimiter, limiter)
            val headers = headersFor(start)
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
            if (start.isStream) {
                val result = hls.download(
                    HlsDownloader.Params(
                        playlistUrl = start.url,
                        target = { openTarget(id) },
                        meta = meta,
                        connections = start.connections,
                        limiters = limiters,
                        headers = headers,
                    ),
                    report,
                )
                update(id) {
                    it.copy(totalBytes = result.totalBytes, downloadedBytes = result.totalBytes, resumable = true, speedBps = 0, activeConnections = 0)
                }
            } else {
                val result = downloader.download(
                    SegmentedDownloader.Params(
                        url = start.url,
                        target = { openTarget(id) },
                        meta = meta,
                        connections = start.connections,
                        validator = start.validator,
                        limiters = limiters,
                        headers = headers,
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

        update(id) { it.copy(status = DownloadStatus.SAVING, speedBps = 0, activeConnections = 0) }
        val current = get(id) ?: return
        val ref = current.targetRef ?: throw StorageException(IOException("No target file"))
        val saved = try {
            withContext(Io.dispatcher) { saver.finish(ref, current.fileName, current.mimeType) }
        } catch (e: IOException) {
            throw StorageException(e)
        }
        meta.delete()
        update(id) {
            it.copy(
                status = DownloadStatus.COMPLETED,
                targetRef = null,
                savedUri = saved.uri,
                savedPath = saved.displayPath,
                errorCode = null,
            ).withEvent(DownloadEvent.COMPLETED)
        }
        get(id)?.let { notifier.completed(it) }
    }

    private fun fail(id: Long, code: String) {
        update(id) {
            it.copy(status = DownloadStatus.FAILED, errorCode = code, speedBps = 0, activeConnections = 0)
                .withEvent(DownloadEvent.FAILED, code)
        }
        get(id)?.let { notifier.failed(it) }
    }

    private fun looksLikeFullDisk(e: IOException): Boolean {
        val text = generateSequence<Throwable>(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        return text.contains("ENOSPC") || text.contains("No space left", ignoreCase = true)
    }

    // ---- Helpers ----

    private fun update(id: Long, change: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) change(it) else it } }
        markDirty()
    }

    private fun markDirty() {
        dirty.trySend(Unit)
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

    private fun uniqueName(wanted: String, taken: Set<String>): String {
        if (wanted.lowercase() !in taken) return wanted
        val dot = wanted.lastIndexOf('.').takeIf { it > 0 }
        val stem = if (dot != null) wanted.substring(0, dot) else wanted
        val ext = if (dot != null) wanted.substring(dot) else ""
        var n = 1
        while ("$stem ($n)$ext".lowercase() in taken) n++
        return "$stem ($n)$ext"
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
        private const val MAX_AUTO_RETRIES = 3
        private const val PUBLISH_INTERVAL_MS = 400L
        private const val SAVE_INTERVAL_MS = 2000L
    }
}
