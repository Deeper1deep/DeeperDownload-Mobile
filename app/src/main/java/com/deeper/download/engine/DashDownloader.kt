package com.deeper.download.engine

import com.deeper.download.core.DashManifest
import com.deeper.download.core.DashPiece
import com.deeper.download.core.DashPlanException
import com.deeper.download.core.DashProblem
import com.deeper.download.core.DashRepresentation
import com.deeper.download.core.DashTrack
import com.deeper.download.core.RateLimiter
import com.deeper.download.core.RequestContext
import com.deeper.download.core.dashProblem
import com.deeper.download.core.dashTrack
import com.deeper.download.core.parseDashManifest
import com.deeper.download.core.readAtMost
import com.deeper.download.core.selectDashTracks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Reads a DASH manifest, at most [MAX_MANIFEST_BYTES] of it. */
internal suspend fun fetchDashManifest(client: OkHttpClient, url: String, context: RequestContext?): DashManifest {
    val builder = Request.Builder().url(url)
    if (context != null) builder.tag(RequestContext::class.java, context)
    val request = builder.build()
    val (text, effectiveUrl) = withHttpRetry {
        client.newCall(request).executeCancellable { resp ->
            if (!resp.isSuccessful) throw statusError(resp, DashDownloader.STAGE_MANIFEST, url)
            context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            val body = resp.body ?: throw IOException("Empty response")
            val bytes = readAtMost(body.byteStream(), DashDownloader.MAX_MANIFEST_BYTES)
                ?: throw HlsDownloader.UnsupportedStreamException("The manifest is too large")
            bytes.decodeToString() to resp.request.url.toString()
        }
    }
    return parseDashManifest(text, effectiveUrl) ?: throw HlsDownloader.UnsupportedStreamException("Not a DASH manifest")
}

/**
 * Downloads the picture and sound tracks of a DASH presentation into separate files; the caller joins
 * them with ffmpeg. Segments are fetched several at a time and written in order, and a small progress
 * file lets a stopped download continue from the next segment. Live, protected and multi-period
 * presentations are refused.
 */
class DashDownloader(private val client: OkHttpClient) {

    /** The quality chosen earlier is no longer in the manifest. */
    class QualityGone : IOException("The chosen quality is gone")

    data class Params(
        val manifestUrl: String,
        /** The stored choice, see [com.deeper.download.core.DashChoice.key]. */
        val key: String,
        /** Private folder for the track files; kept between attempts for resuming. */
        val workDir: File,
        val connections: Int,
        val limiters: List<RateLimiter> = emptyList(),
        val context: RequestContext? = null,
    )

    /** The finished track files; one of them is null for a picture-only or sound-only presentation. */
    data class Result(val video: File?, val audio: File?)

    suspend fun download(p: Params, onProgress: (done: Long, estimatedTotal: Long, connections: Int) -> Unit): Result {
        val scopedStore = p.context?.scopedCookies ?: com.deeper.download.core.ScopedCookieStore()
        val q = if (p.context != null) p.copy(context = p.context.copy(scopedCookies = scopedStore)) else p
        val manifest = fetchDashManifest(client, q.manifestUrl.substringBefore('#'), q.context)
        when (dashProblem(manifest)) {
            DashProblem.LIVE -> throw HlsDownloader.UnsupportedStreamException("Live streams cannot be downloaded")
            DashProblem.PROTECTED -> throw HlsDownloader.UnsupportedStreamException("Protected content cannot be downloaded")
            DashProblem.MULTI_PERIOD -> throw HlsDownloader.UnsupportedStreamException("Multi-period streams are not supported")
            DashProblem.EMPTY -> throw HlsDownloader.UnsupportedStreamException("The manifest has no media")
            null -> Unit
        }
        val (video, audio) = selectDashTracks(manifest, q.key) ?: throw QualityGone()
        val plans = try {
            listOfNotNull(
                video?.let { Planned("video", it, dashTrack(it, manifest.durationSeconds)) },
                audio?.let { Planned("audio", it, dashTrack(it, manifest.durationSeconds)) },
            )
        } catch (e: DashPlanException) {
            throw HlsDownloader.UnsupportedStreamException(e.message ?: "Unsupported manifest")
        }
        q.workDir.mkdirs()

        // The total is estimated from the bitrates until the segments themselves tell better.
        val estimates = plans.map { ((it.rep.bandwidth / 8.0) * (manifest.durationSeconds ?: 0.0)).toLong() }
        var doneBefore = 0L
        val files = HashMap<String, File>()
        plans.forEachIndexed { index, plan ->
            val rest = estimates.drop(index + 1).sum()
            val file = File(q.workDir, "${plan.name}.part")
            val report = { done: Long, total: Long, connections: Int ->
                onProgress(doneBefore + done, if (total > 0) doneBefore + total + rest else 0, connections)
            }
            if (plan.track.singleFile) {
                downloadFile(q, plan, file, report)
            } else {
                downloadSegments(q, plan.track, file, File(q.workDir, "${plan.name}.meta"), report)
            }
            doneBefore += file.length()
            files[plan.name] = file
        }
        return Result(files["video"], files["audio"])
    }

    private class Planned(val name: String, val rep: DashRepresentation, val track: DashTrack)

    /** A representation that is one file: the segmented downloader brings ranges, resume and verification. */
    private suspend fun downloadFile(p: Params, plan: Planned, file: File, report: (Long, Long, Int) -> Unit) {
        val done = File(p.workDir, "${plan.name}.done")
        if (done.exists() && file.length() > 0 && done.readText() == file.length().toString()) {
            report(file.length(), file.length(), 0)
            return
        }
        SegmentedDownloader(client).download(
            SegmentedDownloader.Params(
                url = plan.track.pieces.single().url,
                target = { FileTarget.open(file) },
                meta = File(p.workDir, "${plan.name}.meta"),
                connections = p.connections,
                limiters = p.limiters,
                context = p.context,
            ),
            report,
        )
        done.writeText(file.length().toString())
    }

    private suspend fun downloadSegments(
        p: Params,
        track: DashTrack,
        file: File,
        meta: File,
        report: (Long, Long, Int) -> Unit,
    ) {
        val pieces = track.pieces
        FileTarget.open(file).use { target ->
            var next = 0
            var offset = 0L
            val saved = readMeta(meta, pieces)
            if (saved != null && saved.second <= target.length()) {
                next = saved.first
                offset = saved.second
            } else {
                meta.delete()
            }
            target.setLength(offset)
            val window = p.connections.coerceIn(1, HlsDownloader.MAX_PARALLEL_PIECES)
            val inFlight = ArrayDeque<Deferred<ByteArray>>()
            var started = next
            val job = currentCoroutineContext().job
            try {
                coroutineScope {
                    while (next < pieces.size) {
                        while (inFlight.size < window && started < pieces.size) {
                            val piece = pieces[started]
                            inFlight.addLast(async(Io.dispatcher) { fetchPiece(p, piece) })
                            started++
                        }
                        val bytes = inFlight.removeFirst().await()
                        throttle(p.limiters, bytes.size, job)
                        target.write(bytes, bytes.size, offset)
                        offset += bytes.size
                        next++
                        report(offset, offset / next * pieces.size, inFlight.size + 1)
                        if (next % META_EVERY == 0) {
                            target.sync()
                            writeMeta(meta, pieces, next, offset)
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Io.dispatcher) {
                    runCatching {
                        target.sync()
                        if (next > 0) writeMeta(meta, pieces, next, offset)
                    }
                }
            }
        }
    }

    private suspend fun fetchPiece(p: Params, piece: DashPiece): ByteArray {
        var failures = 0
        while (true) {
            try {
                return withHttpRetry { requestPiece(p, piece) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SegmentedDownloader.HttpStatusException) {
                throw e
            } catch (e: HlsDownloader.UnsupportedStreamException) {
                throw e
            } catch (e: BlockedRedirectException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (++failures > MAX_PIECE_RETRIES) throw e
                delay(RETRY_DELAY_MS * failures)
            }
        }
    }

    private suspend fun requestPiece(p: Params, piece: DashPiece): ByteArray {
        val builder = Request.Builder().url(piece.url)
        piece.range?.let { builder.header("Range", "bytes=$it") }
        p.context?.let { builder.tag(RequestContext::class.java, it.forSubrequest(p.manifestUrl.substringBefore('#'))) }
        return client.newCall(builder.build()).executeCancellable { resp ->
            if (!resp.isSuccessful) throw statusError(resp, STAGE_SEGMENT, piece.url)
            // A whole file in answer to a range request would be joined in the wrong place.
            if (piece.range != null && resp.code != 206) {
                throw HlsDownloader.UnsupportedStreamException("The server ignored a byte range")
            }
            p.context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            if (resp.header("Content-Type")?.startsWith("text/html", ignoreCase = true) == true) {
                throw HlsDownloader.UnsupportedStreamException("Server returned a web page instead of media")
            }
            val body = resp.body ?: throw IOException("Empty response")
            val declared = body.contentLength()
            val bytes = readAtMost(body.byteStream(), MAX_PIECE_BYTES)
                ?: throw HlsDownloader.UnsupportedStreamException("A segment is too large")
            if (bytes.isEmpty()) throw IOException("Empty segment")
            if (declared >= 0 && bytes.size.toLong() != declared) throw IOException("Connection closed early")
            bytes
        }
    }

    // ---- Resume data: which segment comes next and how many bytes are already in the file ----

    /** Signed addresses change between manifest reads, so segments are recognised by their path only. */
    private fun identity(pieces: List<DashPiece>): String =
        pieces.first().url.substringBefore('?') + "|" + pieces.last().url.substringBefore('?') + "|" + pieces.size

    private fun writeMeta(file: File, pieces: List<DashPiece>, next: Int, offset: Long) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("id", identity(pieces)).put("next", next).put("offset", offset).toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun readMeta(file: File, pieces: List<DashPiece>): Pair<Int, Long>? = try {
        val json = JSONObject(file.readText())
        val next = json.getInt("next")
        val offset = json.getLong("offset")
        if (json.getString("id") == identity(pieces) && next in 0..pieces.size && offset >= 0) next to offset else null
    } catch (e: Exception) {
        null
    }

    companion object {
        const val MAX_MANIFEST_BYTES = 5 * 1024 * 1024
        internal const val STAGE_MANIFEST = "master"
        internal const val STAGE_SEGMENT = "segment"
        private const val MAX_PIECE_BYTES = 64 * 1024 * 1024
        private const val MAX_PIECE_RETRIES = 3
        private const val RETRY_DELAY_MS = 1000L
        private const val META_EVERY = 5
    }
}
