package com.deeper.download.engine

import com.deeper.download.core.RateLimiter
import com.deeper.download.core.RequestContext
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Downloads an HLS stream (a playlist of small pieces) and joins the pieces into one file.
 *
 * Pieces are fetched several at a time but written in order, straight into the target, so the file
 * grows as it goes and nothing is kept elsewhere. Progress is a segment number and a byte offset in a
 * small file, so a stopped download continues from the next piece. Servers that sign their piece
 * addresses re-sign them on every playlist fetch, so resume data and mid-download refreshes match the
 * stream by its structure (piece count, sequence, durations, address without the query), never by an
 * exact signed URL: a retry or a pause and resume keeps the pieces already written. The result is a
 * `.ts` file (or `.mp4` for streams made of fragmented MP4); it is a plain join of the pieces, not a
 * re-encode.
 */
class HlsDownloader(private val client: OkHttpClient) {

    class UnsupportedStreamException(reason: String) : IOException(reason)

    data class Params(
        /** Address of the playlist of one quality level. */
        val playlistUrl: String,
        val target: () -> DownloadTarget,
        val meta: File,
        /** How many pieces are fetched at the same time. */
        val connections: Int,
        val limiters: List<RateLimiter> = emptyList(),
        val headers: Map<String, String> = emptyMap(),
        /**
         * The page context this stream belongs to. Carried as a request tag
         * (never materialised into [headers]): the interceptor re-derives
         * Referer/Origin/UA/cookies for every sub-request from the playlist
         * URL it was resolved from. [headers] stays for explicit
         * caller-owned headers only; the engine passes an empty map.
         */
        val context: RequestContext? = null,
        /**
         * The variant URL the user chose, when the caller knows it. When a
         * (nested) master playlist lists that exact URL, it is preferred
         * over the highest rendition (D09); otherwise the first
         * non-separate-audio variant wins, as before. The engine passes
         * the candidate URL here.
         */
        val preferredVariantUrl: String? = null,
    )

    /**
     * The download's size plus the container actually observed in the
     * bytes (D29): `mp4` when an init section or first segment carries
     * an fMP4 `ftyp` box, `ts` when it starts with the MPEG-TS sync
     * byte, null when neither signal was seen (e.g. a resumed download
     * whose first bytes were written by an earlier run). The engine
     * corrects the item name before finish when this disagrees with
     * the name chosen from the playlist/MIME alone; MIME is never
     * trusted over this signal.
     */
    data class Result(val totalBytes: Long, val observedExtension: String? = null)

    private class Committed(val next: Int, val offset: Long)

    suspend fun download(p: Params, onProgress: (done: Long, estimatedTotal: Long, connections: Int) -> Unit): Result {
        // One scoped cookie store for this whole download (D04): cookies
        // captured from the master response reach the variant, key, init
        // and segment requests of this download only, via the tag.
        val scopedStore = p.context?.scopedCookies ?: com.deeper.download.core.ScopedCookieStore()
        val q = if (p.context != null) p.copy(context = p.context.copy(scopedCookies = scopedStore)) else p
        val firstLoad = fetchPlaylist(q)
        var playlist = firstLoad.media
        var playlistUrl = firstLoad.playlistUrl
        var key = loadKey(q, playlist, playlistUrl)
        // Signed piece addresses expire while a long download runs: how often
        // this run has re-fetched the playlist for fresh ones.
        var urlRefreshes = 0

        // The container actually seen in the bytes (D29): the init
        // section first, else the first segment written in this run.
        var observedExtension: String? = null
        val target = q.target()
        try {
            var next = 0
            var offset = 0L
            val saved = readMeta(q.meta, playlist)
            if (saved != null && saved.offset <= target.length()) {
                next = saved.next
                offset = saved.offset
                target.setLength(offset)
            } else {
                q.meta.delete()
                target.setLength(0)
            }
            if (next == 0) {
                playlist.initSegmentUrl?.let { initUrl ->
                    val fetched = fetchPiece(q, initUrl, playlistUrl, STAGE_INIT)
                    val bytes = fetched.bytes
                    if (observedExtension == null) observedExtension = sniffHlsContainer(bytes)
                    target.write(bytes, bytes.size, offset)
                    offset += bytes.size
                }
            }

            val window = q.connections.coerceIn(1, MAX_PARALLEL_PIECES)
            var committed: Committed? = null
            val firstOfRun = next
            val job = currentCoroutineContext().job
            try {
                // When a piece's signed address expires mid-download the
                // playlist is re-fetched for fresh addresses and the run
                // goes on from the same piece, never from zero. A re-fetched
                // playlist that is not the same stream rethrows the error.
                while (next < playlist.segments.size) {
                    try {
                        coroutineScope {
                            val inFlight = ArrayDeque<Deferred<ByteArray>>()
                            var started = next
                            while (next < playlist.segments.size) {
                                while (inFlight.size < window && started < playlist.segments.size) {
                                    val index = started
                                    inFlight.addLast(async(Io.dispatcher) { piece(q, playlist, playlistUrl, index, key) })
                                    started++
                                }
                                val bytes = inFlight.removeFirst().await()
                                if (observedExtension == null) observedExtension = sniffHlsContainer(bytes)
                                throttle(q.limiters, bytes.size, job)
                                target.write(bytes, bytes.size, offset)
                                offset += bytes.size
                                next++
                                committed = Committed(next, offset)
                                val doneInRun = next - firstOfRun
                                val estimate = if (doneInRun > 0) offset * playlist.segments.size / next else offset
                                onProgress(offset, estimate, inFlight.size + 1)
                                if (doneInRun % META_EVERY == 0) writeMeta(q.meta, playlist, next, offset)
                            }
                        }
                    } catch (e: ExpiredAddressException) {
                        currentCoroutineContext().ensureActive()
                        urlRefreshes++
                        if (urlRefreshes > MAX_URL_REFRESHES) throw e.origin
                        val fresh = fetchPlaylist(q)
                        if (!sameStream(playlist, fresh.media)) throw e.origin
                        playlist = fresh.media
                        playlistUrl = fresh.playlistUrl
                        key = loadKey(q, playlist, playlistUrl)
                    }
                }
            } finally {
                withContext(NonCancellable + Io.dispatcher) {
                    runCatching { target.sync() }
                    val c = committed
                    if (c != null) runCatching { writeMeta(q.meta, playlist, c.next, c.offset) }
                }
            }
            // Final validation (D06/D25): every segment must have been
            // written and the file must hold exactly what was written.
            // The resume data is deleted only after this passes, so a
            // short or corrupt run is never marked complete and can
            // resume instead of looking finished.
            if (next != playlist.segments.size || offset <= 0) {
                throw UnsupportedStreamException("Incomplete stream: ${next} of ${playlist.segments.size} pieces written")
            }
            val finalLength = runCatching { target.length() }.getOrNull()
            if (finalLength != null && finalLength != offset) {
                throw UnsupportedStreamException("Incomplete stream: file holds $finalLength of $offset bytes")
            }
            q.meta.delete()
            onProgress(offset, offset, 0)
            return Result(offset, observedExtension)
        } finally {
            runCatching { target.close() }
        }
    }

    /** A media playlist plus the URL it was fetched from: sub-requests derive their Referer from that URL. */
    private data class LoadedPlaylist(val media: HlsPlaylist.Media, val playlistUrl: String, val requestedUrl: String)

    private suspend fun fetchPlaylist(p: Params): LoadedPlaylist {
        // Master playlists may nest: a chosen variant URL can itself be a
        // master. Walk at most three master levels, honouring the chosen
        // variant identity at each one (D09). Every fetch is retried on
        // transient statuses (D05) and resolved against the *effective*
        // (post-redirect) URL of the previous fetch (D02); the requested
        // URL is kept only for diagnostics.
        var fetchUrl = p.playlistUrl
        var chainUrl: String? = null
        var stage = STAGE_MASTER
        var requestedUrl = p.playlistUrl
        repeat(MAX_MASTER_LEVELS) {
            val fetched = withHttpRetry { fetchBytes(p, fetchUrl, chainUrl, stage) }
            val text = fetched.bytes.decodeToString()
            val parsed = HlsPlaylist.parse(text, fetched.effectiveUrl)
                ?: throw UnsupportedStreamException("Not a playlist")
            if (parsed is HlsPlaylist.Media) {
                val loaded = LoadedPlaylist(parsed, fetched.effectiveUrl, requestedUrl)
                val media = loaded.media
                if (!media.ended) throw UnsupportedStreamException("Live streams cannot be downloaded")
                if (!media.supported) throw UnsupportedStreamException("This kind of stream is not supported")
                return loaded
            }
            val master = parsed as HlsPlaylist.Master
            val best = chooseVariant(master, p.preferredVariantUrl)
                ?: throw UnsupportedStreamException(
                    if (master.needsSeparateAudio) {
                        "This stream needs a separate audio track, which is not supported"
                    } else {
                        "No usable quality"
                    },
                )
            chainUrl = fetched.effectiveUrl
            requestedUrl = best.url
            fetchUrl = best.url
            stage = STAGE_VARIANT
        }
        throw UnsupportedStreamException("Too many nested playlists")
    }

    /** The variant to fetch from a master: the chosen URL when listed, else the first complete (non-separate-audio) variant. */
    private fun chooseVariant(master: HlsPlaylist.Master, preferredUrl: String? = null): HlsVariant? {
        val preferred = preferredUrl
        if (preferred != null) master.variants.firstOrNull { it.url == preferred }?.let { return it }
        return master.variants.firstOrNull { !it.separateAudio }
    }

    private suspend fun loadKey(p: Params, playlist: HlsPlaylist.Media, playlistUrl: String): ByteArray? {
        if (playlist.encryption != HlsPlaylist.Encryption.AES_128) return null
        val fetched = withHttpRetry {
            fetchBytes(p, playlist.keyUrl ?: throw UnsupportedStreamException("Missing key"), playlistUrl, STAGE_KEY)
        }
        val key = fetched.bytes
        if (key.size != 16) throw UnsupportedStreamException("Unexpected key")
        return key
    }

    private suspend fun piece(p: Params, playlist: HlsPlaylist.Media, playlistUrl: String, index: Int, key: ByteArray?): ByteArray {
        val fetched = fetchPiece(p, playlist.segments[index].url, playlistUrl, STAGE_SEGMENT)
        val raw = fetched.bytes
        if (key == null) return raw
        val iv = ivFor(playlist, index)
        return try {
            Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                doFinal(raw)
            }
        } catch (e: Exception) {
            throw IOException("Could not decrypt piece $index", e)
        }
    }

    /**
     * Fetches media bytes, translating an expired signed address (401/403/410) into
     * [ExpiredAddressException] so the download loop can re-fetch the playlist for fresh
     * addresses instead of failing the piece. Every other status propagates unchanged.
     */
    private suspend fun fetchPiece(p: Params, url: String, chainUrl: String?, stage: String): Fetched =
        try {
            fetchWithRetry(p, url, chainUrl, stage)
        } catch (e: SegmentedDownloader.HttpStatusException) {
            if (e.code == 401 || e.code == 403 || e.code == 410) throw ExpiredAddressException(e)
            throw e
        }

    private suspend fun fetchWithRetry(p: Params, url: String, chainUrl: String? = null, stage: String): Fetched {
        var failures = 0
        while (true) {
            try {
                val fetched = withHttpRetry { fetchBytes(p, url, chainUrl, stage) }
                return Fetched(
                    validateMediaBytes(fetched, stage),
                    fetched.effectiveUrl,
                    fetched.requestedUrl,
                    fetched.contentType,
                    fetched.contentLength,
                    fetched.compressed,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SegmentedDownloader.HttpStatusException) {
                throw e
            } catch (e: UnsupportedStreamException) {
                // A validation failure is final: retrying the same bytes
                // cannot make a web page into a segment (D06).
                throw e
            } catch (e: BlockedRedirectException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failures++
                if (failures > MAX_PIECE_RETRIES) throw e
                delay(RETRY_BASE_DELAY_MS * failures)
            }
        }
    }

    /**
     * Segment/init validation (D06): a body that is shorter than its
     * declared length, an HTML error page served as 200, or an empty body
     * is a stream failure, never bytes to join into the output. The
     * length check is skipped for chunked or compressed bodies, where
     * no reliable declared length exists.
     */
    private fun validateMediaBytes(fetched: Fetched, stage: String): ByteArray {
        val type = fetched.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (type == "text/html" || type == "application/xhtml+xml") {
            throw UnsupportedStreamException("Server returned a web page instead of media ($stage)")
        }
        val bytes = fetched.bytes
        if (bytes.isEmpty()) throw UnsupportedStreamException("Empty media body ($stage)")
        if (fetched.contentLength >= 0 && !fetched.compressed && bytes.size.toLong() != fetched.contentLength) {
            throw UnsupportedStreamException(
                "Incomplete $stage: received ${bytes.size} of ${fetched.contentLength} bytes",
            )
        }
        return bytes
    }

    /** One fetched response: its bytes plus the URL it was really fetched from (D02) and the metadata validation needs (D06). */
    private class Fetched(
        val bytes: ByteArray,
        /** The URL after redirects; relative references in a playlist resolve against this. */
        val effectiveUrl: String,
        /** The URL that was requested, kept only for diagnostics. */
        val requestedUrl: String,
        val contentType: String?,
        val contentLength: Long,
        /** True when the body arrived compressed, so its declared length does not describe the decoded bytes. */
        val compressed: Boolean,
    )

    private suspend fun fetchBytes(p: Params, url: String, chainUrl: String? = null, stage: String): Fetched {
        val context = p.context?.let { if (chainUrl != null) it.forSubrequest(chainUrl) else it }
        val builder = Request.Builder().url(url)
        p.headers.forEach { (k, v) -> builder.header(k, v) }
        if (context != null) builder.tag(RequestContext::class.java, context)
        val request = builder.build()
        return client.newCall(request).executeCancellable { resp ->
            if (!resp.isSuccessful) throw statusError(resp, stage, url)
            // Capture Set-Cookie into this download's scoped store (D04)
            // before reading the body, so later sub-requests carry it.
            context?.scopedCookies?.storeFrom(resp.request.url.toString(), resp.headers("Set-Cookie"))
            val body = resp.body ?: throw IOException("Empty response")
            val contentType = resp.header("Content-Type")
            val contentLength = body.contentLength()
            val compressed = resp.header("Content-Encoding")?.takeIf { it.isNotBlank() && !it.equals("identity", ignoreCase = true) } != null
            val out = ByteArrayOutputStream(body.contentLength().coerceIn(1024, 8L * 1024 * 1024).toInt())
            val buf = ByteArray(64 * 1024)
            val input = body.byteStream()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_PIECE_BYTES) throw IOException("Piece is too large")
            }
            Fetched(
                out.toByteArray(),
                resp.request.url.toString(),
                url,
                contentType,
                contentLength,
                compressed,
            )
        }
    }

    // ---- Resume data: which piece comes next and how many bytes are already in the file ----

    private class Saved(val next: Int, val offset: Long)

    /** A piece's signed address expired mid-download; [origin] is the server's answer. */
    private class ExpiredAddressException(val origin: SegmentedDownloader.HttpStatusException) : IOException(origin)

    private fun writeMeta(file: File, playlist: HlsPlaylist.Media, next: Int, offset: Long) {
        val json = JSONObject()
            .put("v", 2)
            .put("fp", streamFingerprint(playlist))
            .put("next", next)
            .put("offset", offset)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun readMeta(file: File, playlist: HlsPlaylist.Media): Saved? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(file.readText())
            val matches = when (json.getInt("v")) {
                // The same stream may come back with re-signed piece
                // addresses: the fingerprint compares structure, not URLs.
                2 -> json.getString("fp") == streamFingerprint(playlist)
                // Resume data written before fingerprints still counts when
                // the first piece's address is unchanged.
                1 -> json.getInt("count") == playlist.segments.size &&
                    json.getString("first") == playlist.segments.first().url
                else -> false
            }
            if (!matches) return null
            val next = json.getInt("next")
            val offset = json.getLong("offset")
            if (next !in 0..playlist.segments.size || offset < 0) null else Saved(next, offset)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val MAX_PARALLEL_PIECES = 8
        private const val MAX_PIECE_RETRIES = 3
        private const val RETRY_BASE_DELAY_MS = 1000L
        private const val MAX_PIECE_BYTES = 64 * 1024 * 1024
        private const val META_EVERY = 5
        private const val MAX_MASTER_LEVELS = 3
        private const val MAX_URL_REFRESHES = 3
        internal const val STAGE_MASTER = "master"
        internal const val STAGE_VARIANT = "variant"
        internal const val STAGE_KEY = "key"
        internal const val STAGE_INIT = "init"
        internal const val STAGE_SEGMENT = "segment"

        /** The part of a piece's address that survives re-signing: everything before the query string. */
        internal fun unsignedUrl(url: String): String = url.substringBefore('?')

        /**
         * A fingerprint of what a media playlist points to, stable across re-signed addresses:
         * the piece count, the first sequence number, the per-piece durations and the first
         * piece's address without its query. Two playlists with the same fingerprint describe
         * the same stream even when their query tokens differ; a different quality, an
         * edited playlist or another title fingerprints differently.
         */
        internal fun streamFingerprint(playlist: HlsPlaylist.Media): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            for (segment in playlist.segments) {
                var ms = (segment.durationSeconds * 1000).toLong()
                val bytes = ByteArray(8)
                for (i in 7 downTo 0) {
                    bytes[i] = (ms and 0xff).toByte()
                    ms = ms shr 8
                }
                digest.update(bytes)
            }
            val durations = digest.digest().joinToString("") { "%02x".format(java.util.Locale.US, it) }
            val first = playlist.segments.firstOrNull()?.let { unsignedUrl(it.url) }.orEmpty()
            return "${playlist.segments.size}|${playlist.firstSequence}|$durations|$first"
        }

        /** True when two media playlists describe the same stream, ignoring re-signed query tokens. */
        internal fun sameStream(a: HlsPlaylist.Media, b: HlsPlaylist.Media): Boolean =
            streamFingerprint(a) == streamFingerprint(b)

        /**
         * The container a segment's first bytes prove (D29, minimal safe
         * sniffing): an fMP4 `ftyp` box at offset 4 means fragmented MP4,
         * a leading `0x47` sync byte means MPEG-TS. Anything else returns
         * null — the caller keeps the playlist-derived extension rather
         * than guessing. Only the first bytes are read; the whole segment
         * is never inspected for this.
         */
        internal fun sniffHlsContainer(bytes: ByteArray): String? {
            if (bytes.size >= 8 &&
                bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
                bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
            ) {
                return "mp4"
            }
            if (bytes.isNotEmpty() && bytes[0] == 0x47.toByte()) return "ts"
            return null
        }

        /**
         * The vector for a piece: the IV in force for that segment (IV
         * rotation, D07), else the playlist's IV, else the piece's
         * sequence number.
         */
        fun ivFor(playlist: HlsPlaylist.Media, index: Int): ByteArray {
            val iv = ByteArray(16)
            // When the playlist carries per-segment IVs, a null entry
            // means "no IV on this segment's KEY": derive from the
            // sequence number, never fall back to an earlier segment's
            // IV. Only playlists without per-segment records at all use
            // the playlist-level IV.
            val hexSource = if (playlist.segmentIvs.isNotEmpty()) playlist.segmentIvs.getOrNull(index) else playlist.ivHex
            val hex = hexSource?.removePrefix("0x")?.removePrefix("0X")
            if (hex != null && hex.length <= 32 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                val padded = hex.padStart(32, '0')
                for (i in 0 until 16) iv[i] = padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            } else {
                var n = playlist.firstSequence + index
                for (i in 15 downTo 8) {
                    iv[i] = (n and 0xff).toByte()
                    n = n shr 8
                }
            }
            return iv
        }
    }
}
