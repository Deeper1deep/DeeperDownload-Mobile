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
 * small file, so a stopped download continues from the next piece. The result is a `.ts` file (or `.mp4`
 * for streams made of fragmented MP4); it is a plain join of the pieces, not a re-encode.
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
    )

    data class Result(val totalBytes: Long)

    private class Committed(val next: Int, val offset: Long)

    suspend fun download(p: Params, onProgress: (done: Long, estimatedTotal: Long, connections: Int) -> Unit): Result {
        val loaded = fetchPlaylist(p)
        val playlist = loaded.media
        val playlistUrl = loaded.playlistUrl
        val segments = playlist.segments
        val key = loadKey(p, playlist, playlistUrl)

        val target = p.target()
        try {
            var next = 0
            var offset = 0L
            val saved = readMeta(p.meta, playlist)
            if (saved != null && saved.offset <= target.length()) {
                next = saved.next
                offset = saved.offset
                target.setLength(offset)
            } else {
                p.meta.delete()
                target.setLength(0)
            }
            if (next == 0) {
                playlist.initSegmentUrl?.let { initUrl ->
                    val bytes = fetchWithRetry(p, initUrl, playlistUrl)
                    target.write(bytes, bytes.size, offset)
                    offset += bytes.size
                }
            }

            val window = p.connections.coerceIn(1, MAX_PARALLEL_PIECES)
            val inFlight = ArrayDeque<Deferred<ByteArray>>()
            var started = next
            var committed: Committed? = null
            val firstOfRun = next
            val job = currentCoroutineContext().job
            try {
                coroutineScope {
                    while (next < segments.size) {
                        while (inFlight.size < window && started < segments.size) {
                            val index = started
                            inFlight.addLast(async(Io.dispatcher) { piece(p, playlist, playlistUrl, index, key) })
                            started++
                        }
                        val bytes = inFlight.removeFirst().await()
                        throttle(p.limiters, bytes.size, job)
                        target.write(bytes, bytes.size, offset)
                        offset += bytes.size
                        next++
                        committed = Committed(next, offset)
                        val doneInRun = next - firstOfRun
                        val estimate = if (doneInRun > 0) offset * segments.size / next else offset
                        onProgress(offset, estimate, inFlight.size + 1)
                        if (doneInRun % META_EVERY == 0) writeMeta(p.meta, playlist, next, offset)
                    }
                }
            } finally {
                withContext(NonCancellable + Io.dispatcher) {
                    runCatching { target.sync() }
                    val c = committed
                    if (c != null) runCatching { writeMeta(p.meta, playlist, c.next, c.offset) }
                }
            }
            p.meta.delete()
            onProgress(offset, offset, 0)
            return Result(offset)
        } finally {
            runCatching { target.close() }
        }
    }

    /** A media playlist plus the URL it was fetched from: sub-requests derive their Referer from that URL. */
    private data class LoadedPlaylist(val media: HlsPlaylist.Media, val playlistUrl: String)

    private suspend fun fetchPlaylist(p: Params): LoadedPlaylist {
        val text = fetchBytes(p, p.playlistUrl).decodeToString()
        val parsed = HlsPlaylist.parse(text, p.playlistUrl) ?: throw UnsupportedStreamException("Not a playlist")
        val loaded = when (parsed) {
            is HlsPlaylist.Media -> LoadedPlaylist(parsed, p.playlistUrl)
            is HlsPlaylist.Master -> {
                val best = parsed.variants.firstOrNull { !it.separateAudio } ?: throw UnsupportedStreamException("No usable quality")
                // The variant is resolved from the master: its request
                // carries the master URL as its chain URL.
                val inner = fetchBytes(p, best.url, p.playlistUrl).decodeToString()
                val media = HlsPlaylist.parse(inner, best.url) as? HlsPlaylist.Media
                    ?: throw UnsupportedStreamException("Not a playlist")
                LoadedPlaylist(media, best.url)
            }
        }
        val media = loaded.media
        if (!media.ended) throw UnsupportedStreamException("Live streams cannot be downloaded")
        if (!media.supported) throw UnsupportedStreamException("This kind of stream is not supported")
        return loaded
    }

    private suspend fun loadKey(p: Params, playlist: HlsPlaylist.Media, playlistUrl: String): ByteArray? {
        if (playlist.encryption != HlsPlaylist.Encryption.AES_128) return null
        val key = fetchBytes(p, playlist.keyUrl ?: throw UnsupportedStreamException("Missing key"), playlistUrl)
        if (key.size != 16) throw UnsupportedStreamException("Unexpected key")
        return key
    }

    private suspend fun piece(p: Params, playlist: HlsPlaylist.Media, playlistUrl: String, index: Int, key: ByteArray?): ByteArray {
        val raw = fetchWithRetry(p, playlist.segments[index].url, playlistUrl)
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

    private suspend fun fetchWithRetry(p: Params, url: String, chainUrl: String? = null): ByteArray {
        var failures = 0
        while (true) {
            try {
                return withHttpRetry { fetchBytes(p, url, chainUrl) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SegmentedDownloader.HttpStatusException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failures++
                if (failures > MAX_PIECE_RETRIES) throw e
                delay(RETRY_BASE_DELAY_MS * failures)
            }
        }
    }

    private suspend fun fetchBytes(p: Params, url: String, chainUrl: String? = null): ByteArray {
        val context = p.context?.let { if (chainUrl != null) it.forSubrequest(chainUrl) else it }
        val builder = Request.Builder().url(url)
        p.headers.forEach { (k, v) -> builder.header(k, v) }
        if (context != null) builder.tag(RequestContext::class.java, context)
        val request = builder.build()
        return client.newCall(request).executeCancellable { resp ->
            if (!resp.isSuccessful) throw statusError(resp)
            val body = resp.body ?: throw IOException("Empty response")
            val out = ByteArrayOutputStream(body.contentLength().coerceIn(1024, 8L * 1024 * 1024).toInt())
            val buf = ByteArray(64 * 1024)
            val input = body.byteStream()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_PIECE_BYTES) throw IOException("Piece is too large")
            }
            out.toByteArray()
        }
    }

    // ---- Resume data: which piece comes next and how many bytes are already in the file ----

    private class Saved(val next: Int, val offset: Long)

    private fun writeMeta(file: File, playlist: HlsPlaylist.Media, next: Int, offset: Long) {
        val json = JSONObject()
            .put("v", 1)
            .put("count", playlist.segments.size)
            .put("first", playlist.segments.first().url)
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
            if (json.getInt("v") != 1 || json.getInt("count") != playlist.segments.size) return null
            if (json.getString("first") != playlist.segments.first().url) return null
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

        /** The vector for a piece: the one in the playlist, or the piece's sequence number. */
        fun ivFor(playlist: HlsPlaylist.Media, index: Int): ByteArray {
            val iv = ByteArray(16)
            val hex = playlist.ivHex?.removePrefix("0x")?.removePrefix("0X")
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
