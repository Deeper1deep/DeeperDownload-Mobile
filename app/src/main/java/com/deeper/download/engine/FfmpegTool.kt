package com.deeper.download.engine

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File

/**
 * Runs ffmpeg (the ffmpeg-kit audio build, LGPL-3.0, linked as a separate library) for the jobs
 * Android's own muxer cannot do: joining VP9, AV1 and WebM pictures with their sound, and turning
 * sound into MP3. Joining copies the streams as they are, so nothing is re-encoded.
 */
object FfmpegTool {
    /** The container a join writes: MP4 for MP4 pictures, WebM for WebM pictures. */
    enum class Container(val format: String) { MP4("mp4"), WEBM("webm") }

    /** Arguments that copy [video] and [audio] into one file of [container]. Pure, so it is tested. */
    internal fun joinArgs(video: File, audio: File, out: File, container: Container): Array<String> = arrayOf(
        "-y", "-hide_banner", "-loglevel", "error",
        "-i", video.absolutePath, "-i", audio.absolutePath,
        "-map", "0:v:0", "-map", "1:a:0",
        "-c", "copy",
        "-f", container.format,
        out.absolutePath,
    )

    /** Arguments that turn [input] into an MP3 (LAME, variable quality about 190 kbit/s). */
    internal fun mp3Args(input: File, out: File): Array<String> = arrayOf(
        "-y", "-hide_banner", "-loglevel", "error",
        "-i", input.absolutePath,
        "-vn", "-map", "0:a:0",
        "-c:a", "libmp3lame", "-q:a", "2",
        "-f", "mp3",
        out.absolutePath,
    )

    /** Arguments that keep [startMs] to [endMs] (0 = to the end) of [input] without re-encoding. The cut starts at the nearest earlier key frame. */
    internal fun trimArgs(input: File, out: File, startMs: Long, endMs: Long): Array<String> {
        val args = mutableListOf("-y", "-hide_banner", "-loglevel", "error")
        if (startMs > 0) args += listOf("-ss", seconds(startMs))
        args += listOf("-i", input.absolutePath)
        if (endMs > 0) args += listOf("-t", seconds(endMs - startMs))
        args += listOf("-map", "0:v?", "-map", "0:a?", "-c", "copy", "-avoid_negative_ts", "make_zero", out.absolutePath)
        return args.toTypedArray()
    }

    /** Arguments that wrap the pieces of a stream (MPEG-TS) into an MP4 without re-encoding. */
    internal fun remuxArgs(input: File, out: File): Array<String> = arrayOf(
        "-y", "-hide_banner", "-loglevel", "error",
        "-i", input.absolutePath,
        "-map", "0:v?", "-map", "0:a?",
        "-c", "copy", "-bsf:a", "aac_adtstoasc",
        "-movflags", "+faststart",
        "-f", "mp4",
        out.absolutePath,
    )

    /** Arguments that rewrite one downloaded track (DASH segments joined end to end) as a proper file. */
    internal fun copyArgs(input: File, out: File, container: Container): Array<String> = arrayOf(
        "-y", "-hide_banner", "-loglevel", "error",
        "-i", input.absolutePath,
        "-map", "0:v?", "-map", "0:a?",
        "-c", "copy",
        "-f", container.format,
        out.absolutePath,
    )

    internal const val STALL_MS = 300_000L
    private const val WATCH_INTERVAL_MS = 2_000L

    /** True when nothing was written for [STALL_MS]. */
    internal fun isStalled(lastChangeMs: Long, nowMs: Long): Boolean = nowMs - lastChangeMs >= STALL_MS

    internal fun seconds(ms: Long): String = String.format(java.util.Locale.US, "%d.%03d", ms / 1000, ms % 1000)

    suspend fun trim(input: File, out: File, startMs: Long, endMs: Long) {
        out.delete()
        run(trimArgs(input, out, startMs, endMs), out)
    }

    /** Copies [input] (a downloaded stream) into an MP4 at [out]; throws [MergeException] when ffmpeg cannot. */
    suspend fun remuxToMp4(input: File, out: File) {
        out.delete()
        run(remuxArgs(input, out), out)
    }

    suspend fun copy(input: File, out: File, container: Container) {
        out.delete()
        run(copyArgs(input, out, container), out)
    }

    suspend fun join(video: File, audio: File, out: File, container: Container) {
        out.delete()
        run(joinArgs(video, audio, out, container), out)
    }

    suspend fun toMp3(input: File, out: File) {
        out.delete()
        run(mp3Args(input, out), out)
    }

    private suspend fun run(args: Array<String>, out: File) {
        val done = CompletableDeferred<Boolean>()
        val session = FFmpegKit.executeWithArgumentsAsync(args) { s ->
            val ok = ReturnCode.isSuccess(s.returnCode)
            // What ffmpeg said is the only way to tell why a merge failed on a given device.
            if (!ok) android.util.Log.w("DeeperFfmpeg", "ffmpeg failed (${s.returnCode}): ${s.allLogsAsString.orEmpty().takeLast(1500)}")
            done.complete(ok)
        }
        val ok = try {
            // A library that stops answering must not hold a download in "saving" for ever:
            // when the output file has not changed for STALL_MS, ffmpeg is stopped and the job fails.
            var lastSize = -1L
            var lastChange = System.currentTimeMillis()
            var stalled = false
            while (!done.isCompleted) {
                delay(WATCH_INTERVAL_MS)
                val size = out.length()
                val now = System.currentTimeMillis()
                if (size != lastSize) {
                    lastSize = size
                    lastChange = now
                } else if (isStalled(lastChange, now)) {
                    stalled = true
                    break
                }
            }
            if (stalled) {
                runCatching { FFmpegKit.cancel(session.sessionId) }
                android.util.Log.w("DeeperFfmpeg", "ffmpeg made no progress for ${STALL_MS / 1000}s; stopped")
                false
            } else {
                done.await()
            }
        } catch (e: CancellationException) {
            runCatching { FFmpegKit.cancel(session.sessionId) }
            out.delete()
            throw e
        }
        if (!ok || !out.isFile || out.length() == 0L) {
            out.delete()
            android.util.Log.w("DeeperFfmpeg", "no output after ffmpeg: ok=$ok exists=${out.isFile} size=${out.length()}")
            throw MergeException("ffmpeg could not finish the file")
        }
    }
}
