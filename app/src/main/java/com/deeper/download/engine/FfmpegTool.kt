package com.deeper.download.engine

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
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
        val session = FFmpegKit.executeWithArgumentsAsync(args) { s -> done.complete(ReturnCode.isSuccess(s.returnCode)) }
        val ok = try {
            done.await()
        } catch (e: CancellationException) {
            runCatching { FFmpegKit.cancel(session.sessionId) }
            out.delete()
            throw e
        }
        if (!ok || !out.isFile || out.length() == 0L) {
            out.delete()
            throw MergeException("ffmpeg could not finish the file")
        }
    }
}
