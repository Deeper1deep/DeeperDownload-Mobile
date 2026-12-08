package com.deeper.download.engine

import com.deeper.download.core.ChunkPlan
import com.deeper.download.core.ContentRange
import com.deeper.download.core.RateLimiter
import com.deeper.download.core.RequestContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Downloads one file over up to 32 connections when the server supports range requests,
 * and over a single connection otherwise.
 *
 * Progress is kept in a small metadata file next to the partial file, so a download can be
 * paused, killed, or interrupted and then continue where it stopped.
 */
class SegmentedDownloader(private val client: OkHttpClient) {

    class HttpStatusException(
        val code: Int,
        val retryAfterMs: Long? = null,
        /** Which fetch failed (`master`, `variant`, `key`, `init`, `segment`, `probe`, `chunk`, `file`): diagnostic metadata only, never shown verbatim with a URL. */
        val stage: String? = null,
        /** The URL that failed, kept in memory only so the engine can record its host. Never logged or persisted whole. */
        val requestUrl: String? = null,
    ) : IOException("HTTP $code")
    class RangeIgnoredException : IOException("The server ignored a range request")

    data class Params(
        val url: String,
        /** Opens the file being written. Called once the server has answered, so a bad link creates nothing. */
        val target: () -> DownloadTarget,
        /** Small bookkeeping file for resuming; it holds progress numbers only, never file data. */
        val meta: File,
        val connections: Int,
        /** ETag or Last-Modified saved from an earlier attempt. */
        val validator: String? = null,
        val limiters: List<RateLimiter> = emptyList(),
        val headers: Map<String, String> = emptyMap(),
        /**
         * The page context this file belongs to, carried as a request tag
         * so the interceptor derives Referer/Origin/UA/cookies per hop.
         * [headers] stays for explicit caller-owned headers only; the
         * engine passes an empty map and the context instead.
         */
        val context: RequestContext? = null,
    )

    data class Result(
        val totalBytes: Long,
        val resumable: Boolean,
        val connectionsUsed: Int,
        val validator: String?,
    )

    private data class Probe(
        val ranged: Boolean,
        val total: Long,
        val validator: String?,
        /** The URL the probe really landed on after redirects (D03); chunk/single requests use this, the stored URL stays [Params.url]. */
        val effectiveUrl: String,
    )

    /** The probe's answer, for callers that only need to verify a download without fetching it (the engine's assembled-shortcut check, D25). */
    internal data class ProbeInfo(val total: Long, val validator: String?)

    internal suspend fun probeInfo(p: Params): ProbeInfo {
        val probe = probe(p)
        return ProbeInfo(probe.total, probe.validator)
    }

    suspend fun download(p: Params, onProgress: (done: Long, total: Long, connections: Int) -> Unit): Result {
        // One scoped cookie store for this whole download (D04), shared
        // by the probe and every chunk/single request via the tag.
        val scopedStore = p.context?.scopedCookies ?: com.deeper.download.core.ScopedCookieStore()
        val q = if (p.context != null) p.copy(context = p.context.copy(scopedCookies = scopedStore)) else p
        var probe = probe(q)
        if (probe.total == 0L) {
            q.meta.delete()
            q.target().use { it.setLength(0) }
            return Result(0, true, 0, probe.validator)
        }
        // If the effective (redirect-target) URL later fails with 403/404,
        // the original URL may redirect somewhere fresh: re-probe once
        // before giving up (D03). A re-probe is pointless when the probe
        // never redirected, so it only happens then.
        var reprobed = false
        while (true) {
            try {
                if (probe.total == 0L) {
                    q.meta.delete()
                    q.target().use { it.setLength(0) }
                    return Result(0, true, 0, probe.validator)
                }
                if (probe.ranged && probe.total > 0) {
                    try {
                        return segmented(q, probe, onProgress)
                    } catch (e: RangeIgnoredException) {
                        // The server stopped honouring ranges halfway: fall back to one plain connection.
                    }
                }
                return single(q, probe, onProgress)
            } catch (e: HttpStatusException) {
                if (!reprobed && (e.code == 403 || e.code == 404) && probe.effectiveUrl != q.url) {
                    reprobed = true
                    probe = probe(q)
                    continue
                }
                throw e
            }
        }
    }

    private fun newRequest(p: Params, fetchUrl: String = p.url): Request.Builder {
        val builder = Request.Builder().url(fetchUrl).header("Accept-Encoding", "identity")
        p.headers.forEach { (k, v) -> builder.header(k, v) }
        if (p.context != null) builder.tag(RequestContext::class.java, p.context)
        return builder
    }

    private fun validatorOf(resp: Response): String? {
        val etag = resp.header("ETag")
        // Weak ETags cannot be used with If-Range.
        return if (etag != null && !etag.startsWith("W/")) etag else resp.header("Last-Modified")
    }

    private suspend fun probe(p: Params): Probe {
        val request = newRequest(p).header("Range", "bytes=0-0").build()
        return withHttpRetry { client.newCall(request).executeCancellable { resp ->
            p.context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            val effectiveUrl = resp.request.url.toString()
            when (resp.code) {
                206 -> {
                    val total = ContentRange.parse(resp.header("Content-Range"))?.total
                    if (total != null) Probe(true, total, validatorOf(resp), effectiveUrl) else Probe(false, -1, validatorOf(resp), effectiveUrl)
                }
                200 -> Probe(false, resp.body?.contentLength() ?: -1, validatorOf(resp), effectiveUrl)
                416 -> {
                    val total = ContentRange.parseUnsatisfiedTotal(resp.header("Content-Range"))
                    if (total == 0L) Probe(true, 0, validatorOf(resp), effectiveUrl) else throw HttpStatusException(416, stage = STAGE_PROBE, requestUrl = effectiveUrl)
                }
                else -> throw statusError(resp, STAGE_PROBE, effectiveUrl)
            }
        } }
    }

    // ---------------------------------------------------------------- single connection

    private suspend fun single(p: Params, probe: Probe, onProgress: (Long, Long, Int) -> Unit): Result {
        p.meta.delete()
        val job = currentCoroutineContext().job
        val total = withHttpRetry { client.newCall(newRequest(p, probe.effectiveUrl).build()).executeCancellable { resp ->
            p.context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            if (!resp.isSuccessful) throw statusError(resp, STAGE_FILE, resp.request.url.toString())
            val body = resp.body ?: throw IOException("Empty response")
            val length = body.contentLength()
            val buf = ByteArray(BUFFER_SIZE)
            var done = 0L
            var lastReport = 0L
            p.target().use { out ->
                out.setLength(0)
                val input = body.byteStream()
                onProgress(0, length, 1)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    throttle(p.limiters, n, job)
                    out.write(buf, n, done)
                    done += n
                    val now = System.nanoTime()
                    if (now - lastReport > REPORT_INTERVAL_NS) {
                        lastReport = now
                        onProgress(done, length, 1)
                    }
                }
            }
            if (length >= 0 && done != length) throw IOException("Connection closed early")
            // A body without a declared length must still match the size the probe saw.
            if (length < 0 && probe.total > 0 && done != probe.total) throw IOException("Connection closed early")
            onProgress(done, done, 1)
            done
        } }
        return Result(total, false, 1, probe.validator ?: p.validator)
    }

    // ---------------------------------------------------------------- several connections

    private class MetaState(
        val total: Long,
        val chunkSize: Long,
        val validator: String?,
        val done: AtomicLongArray,
    ) {
        val count: Int get() = done.length()
        fun start(i: Int) = ChunkPlan.start(i, chunkSize)
        fun end(i: Int) = ChunkPlan.end(i, chunkSize, total)
        fun size(i: Int) = end(i) - start(i)
        fun downloaded(): Long = (0 until count).sumOf { done.get(it) }
    }

    private fun loadOrCreate(p: Params, probe: Probe, target: DownloadTarget): MetaState {
        loadMeta(p, probe, target)?.let { return it }
        p.meta.delete()
        target.setLength(0)
        target.setLength(probe.total)
        val chunkSize = ChunkPlan.chunkSize(probe.total, p.connections)
        val count = ChunkPlan.chunkCount(probe.total, chunkSize)
        return MetaState(probe.total, chunkSize, probe.validator, AtomicLongArray(count))
    }

    private fun loadMeta(p: Params, probe: Probe, target: DownloadTarget): MetaState? {
        if (!p.meta.exists() || target.length() != probe.total) return null
        return try {
            val json = JSONObject(p.meta.readText())
            if (json.getInt("v") != META_VERSION || json.getLong("total") != probe.total) return null
            val stored = json.optString("validator").takeIf { it.isNotEmpty() }
            if (stored != null && stored != probe.validator) return null
            val chunkSize = json.getLong("chunkSize")
            val arr = json.getJSONArray("done")
            if (arr.length() != ChunkPlan.chunkCount(probe.total, chunkSize)) return null
            val done = AtomicLongArray(arr.length())
            for (i in 0 until arr.length()) {
                val size = ChunkPlan.end(i, chunkSize, probe.total) - ChunkPlan.start(i, chunkSize)
                done.set(i, arr.getLong(i).coerceIn(0, size))
            }
            MetaState(probe.total, chunkSize, probe.validator ?: stored, done)
        } catch (e: Exception) {
            null
        }
    }

    /** The progress numbers as they are right now; take it before [DownloadTarget.sync] so it never claims unsynced bytes. */
    private fun snapshot(state: MetaState): LongArray = LongArray(state.count) { state.done.get(it) }

    private fun saveMeta(p: Params, state: MetaState, done: LongArray) {
        val json = JSONObject()
            .put("v", META_VERSION)
            .put("total", state.total)
            .put("chunkSize", state.chunkSize)
        state.validator?.let { json.put("validator", it) }
        val arr = JSONArray()
        for (value in done) arr.put(value)
        json.put("done", arr)
        val tmp = File(p.meta.path + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(p.meta)) {
            p.meta.delete()
            tmp.renameTo(p.meta)
        }
    }

    private suspend fun segmented(p: Params, probe: Probe, onProgress: (Long, Long, Int) -> Unit): Result {
        val target = p.target()
        try {
            return segmentedInto(target, p, probe, onProgress)
        } finally {
            runCatching { target.close() }
        }
    }

    private suspend fun segmentedInto(target: DownloadTarget, p: Params, probe: Probe, onProgress: (Long, Long, Int) -> Unit): Result {
        val state = loadOrCreate(p, probe, target)
        val total = state.total
        val pending = ConcurrentLinkedQueue<Int>()
        for (i in 0 until state.count) if (state.done.get(i) < state.size(i)) pending.add(i)
        val downloaded = AtomicLong(state.downloaded())
        val active = AtomicInteger(0)
        val workers = minOf(p.connections.coerceIn(1, ChunkPlan.MAX_CONNECTIONS), pending.size)

        run {
            try {
                coroutineScope {
                    val ticker = launch {
                        while (isActive) {
                            onProgress(downloaded.get(), total, active.get())
                            delay(TICK_MS)
                        }
                    }
                    val saver = launch {
                        while (isActive) {
                            delay(META_SAVE_MS)
                            withContext(Io.dispatcher) {
                                val done = snapshot(state)
                                target.sync()
                                saveMeta(p, state, done)
                            }
                        }
                    }
                    val jobs = (1..workers).map {
                        launch(Io.dispatcher) {
                            val buf = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val index = pending.poll() ?: break
                                downloadChunk(index, p, probe, state, target, buf, downloaded, active)
                            }
                        }
                    }
                    try {
                        jobs.joinAll()
                    } finally {
                        ticker.cancel()
                        saver.cancel()
                    }
                }
            } finally {
                withContext(NonCancellable + Io.dispatcher) {
                    val done = snapshot(state)
                    // Progress is recorded only for data that reached storage.
                    runCatching {
                        target.sync()
                        saveMeta(p, state, done)
                    }
                }
            }
        }

        for (i in 0 until state.count) {
            if (state.done.get(i) != state.size(i)) throw IOException("Incomplete download")
        }
        p.meta.delete()
        onProgress(total, total, 0)
        return Result(total, true, workers, state.validator ?: p.validator)
    }

    private suspend fun downloadChunk(
        index: Int,
        p: Params,
        probe: Probe,
        state: MetaState,
        target: DownloadTarget,
        buf: ByteArray,
        downloaded: AtomicLong,
        active: AtomicInteger,
    ) {
        var failures = 0
        while (state.done.get(index) < state.size(index)) {
            val before = state.done.get(index)
            try {
                active.incrementAndGet()
                try {
                    withHttpRetry { fetchRange(index, p, probe, state, target, buf, downloaded) }
                } finally {
                    active.decrementAndGet()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                throw e
            } catch (e: RangeIgnoredException) {
                throw e
            } catch (e: BlockedRedirectException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                // A full disk does not get better by asking again.
                if (isDiskFull(e)) throw e
                if (state.done.get(index) > before) failures = 0
                failures++
                if (failures > MAX_CHUNK_RETRIES) throw e
                delay(RETRY_BASE_DELAY_MS * failures)
            }
        }
    }

    private suspend fun fetchRange(
        index: Int,
        p: Params,
        probe: Probe,
        state: MetaState,
        target: DownloadTarget,
        buf: ByteArray,
        downloaded: AtomicLong,
    ) {
        val end = state.end(index)
        val from = state.start(index) + state.done.get(index)
        val builder = newRequest(p, probe.effectiveUrl).header("Range", "bytes=$from-${end - 1}")
        probe.validator?.let { builder.header("If-Range", it) }
        val job = currentCoroutineContext().job
        client.newCall(builder.build()).executeCancellable { resp ->
            p.context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            when (resp.code) {
                206 -> Unit
                200 -> throw RangeIgnoredException()
                else -> throw statusError(resp, STAGE_CHUNK, resp.request.url.toString())
            }
            val range = ContentRange.parse(resp.header("Content-Range"))
            if (range == null || range.start != from) throw IOException("Unexpected Content-Range")
            // The file on the server changed size (no validator caught it): mixing the two would corrupt it.
            val rangeTotal = range.total
            if (rangeTotal != null && rangeTotal != state.total) throw RangeIgnoredException()
            val input = (resp.body ?: throw IOException("Empty response")).byteStream()
            var pos = from
            while (pos < end) {
                val want = minOf(buf.size.toLong(), end - pos).toInt()
                val n = input.read(buf, 0, want)
                if (n < 0) throw IOException("Connection closed early")
                throttle(p.limiters, n, job)
                target.write(buf, n, pos)
                pos += n
                state.done.addAndGet(index, n.toLong())
                downloaded.addAndGet(n.toLong())
                if (!job.isActive) throw CancellationException("cancelled")
            }
        }
    }

    private fun isDiskFull(e: IOException): Boolean = generateSequence<Throwable>(e) { it.cause }
        .any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left", ignoreCase = true) == true }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val META_VERSION = 1
        const val TICK_MS = 250L
        const val META_SAVE_MS = 1500L
        const val REPORT_INTERVAL_NS = 250_000_000L
        const val MAX_CHUNK_RETRIES = 4
        const val RETRY_BASE_DELAY_MS = 1000L
        const val STAGE_PROBE = "probe"
        const val STAGE_FILE = "file"
        const val STAGE_CHUNK = "chunk"
    }
}
