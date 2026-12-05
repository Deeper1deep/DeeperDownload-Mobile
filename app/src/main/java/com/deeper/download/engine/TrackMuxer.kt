package com.deeper.download.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.CancellationSignal
import com.deeper.download.core.MergePlan
import com.deeper.download.core.TrackFile
import com.deeper.download.core.planMerge
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Merging the downloaded video and audio tracks into one file failed (unsupported combination, corrupt track, storage error, or a muxer failure). The partial output is deleted; the source tracks are kept for a retry. */
class MergeException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Merges a downloaded video track and audio track into one file by
 * copying their compressed samples — no decode, no re-encode, no
 * FFmpeg. The only implementation is [MediaMuxerTrackMuxer], over
 * Android's MediaMuxer.
 */
interface TrackMuxer {
    /** True when [plan] is a combination this muxer can merge on this device. */
    fun canMerge(plan: MergePlan): Boolean

    /**
     * Merges [video] and [audio] into [out]. The output container comes
     * from [out]'s extension (`mp4` → MPEG-4, `webm` → WebM) and must
     * agree with the tracks' [MergePlan]. [onProgress] receives 0..1 as
     * samples are copied. [cancel] aborts the copy (the caller's
     * coroutine cancellation aborts it too, via [ensureActive]).
     * Throws [MergeException] on failure (partial output deleted) and
     * [kotlinx.coroutines.CancellationException] on cancellation.
     */
    suspend fun merge(
        video: File,
        audio: File,
        out: File,
        onProgress: (Float) -> Unit,
        cancel: CancellationSignal,
    )
}

/**
 * [TrackMuxer] over [MediaExtractor] + [MediaMuxer]: both inputs are
 * read track by track, both tracks are added to the muxer before it
 * starts, and compressed samples are copied with their original
 * presentation timestamps (~1 MB buffer). Rotation is honoured via
 * [MediaMuxer.setOrientationHint] when the video track reports one.
 * Samples are never written past the shorter valid stream duration.
 * Every failure deletes the partial output and throws
 * [MergeException]; cancellation deletes it too and propagates as a
 * coroutine cancellation.
 */
class MediaMuxerTrackMuxer : TrackMuxer {

    override fun canMerge(plan: MergePlan): Boolean = plan.muxerCanMerge

    override suspend fun merge(
        video: File,
        audio: File,
        out: File,
        onProgress: (Float) -> Unit,
        cancel: CancellationSignal,
    ): Unit = withContext(Io.dispatcher) {
        if (!video.exists() || video.length() <= 0) throw MergeException("Video track is missing or empty")
        if (!audio.exists() || audio.length() <= 0) throw MergeException("Audio track is missing or empty")
        out.parentFile?.mkdirs()
        val totalBytes = video.length() + audio.length()
        val copied = longArrayOf(0L)
        fun report() {
            if (totalBytes > 0) onProgress((copied[0].toFloat() / totalBytes).coerceIn(0f, 1f))
        }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            videoExtractor.setDataSource(video.path)
            audioExtractor.setDataSource(audio.path)
            val videoTrack = findTrack(videoExtractor, "video/")
                ?: throw MergeException("No video track in the downloaded video file")
            val audioTrack = findTrack(audioExtractor, "audio/")
                ?: throw MergeException("No audio track in the downloaded audio file")
            val videoFormat = videoExtractor.getTrackFormat(videoTrack.index)
            val audioFormat = audioExtractor.getTrackFormat(audioTrack.index)

            // Validate the real tracks against the merge plan before
            // writing anything: the muxer must never be asked to write
            // a combination the matrix does not support.
            val plan = planMerge(
                TrackFile(video.name, durationMsOf(videoFormat), videoCodec = codecOf(videoFormat)),
                TrackFile(audio.name, durationMsOf(audioFormat), audioCodec = codecOf(audioFormat)),
            )
            val expectedContainer = when (out.extension.lowercase()) {
                "mp4" -> "mp4"
                "webm" -> "webm"
                else -> throw MergeException("Unsupported merge output extension: ${out.extension}")
            }
            if (!plan.muxerCanMerge || plan.container != expectedContainer) {
                throw MergeException(
                    "Tracks cannot be merged by MediaMuxer into $expectedContainer " +
                        "(plan container=${plan.container}, muxerCanMerge=${plan.muxerCanMerge})",
                )
            }

            val outputFormat = if (expectedContainer == "webm") {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val created = MediaMuxer(out.path, outputFormat)
            muxer = created
            val videoMuxerTrack = created.addTrack(videoFormat)
            val audioMuxerTrack = created.addTrack(audioFormat)
            // Rotation: the video track's rotation, applied as the
            // output orientation hint before the muxer starts.
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                val rotation = videoFormat.getInteger(MediaFormat.KEY_ROTATION)
                if (rotation != 0) created.setOrientationHint(rotation)
            }
            created.start()
            muxerStarted = true

            val minDurationUs = minDurationUs(videoFormat, audioFormat)
            val videoSamples = copyTrack(videoExtractor, videoTrack.index, created, videoMuxerTrack, minDurationUs, copied, totalBytes, onProgress, cancel)
            val audioSamples = copyTrack(audioExtractor, audioTrack.index, created, audioMuxerTrack, minDurationUs, copied, totalBytes, onProgress, cancel)
            if (videoSamples == 0 || audioSamples == 0) {
                throw MergeException("No samples could be copied from one of the tracks")
            }
            try {
                created.stop()
            } catch (e: Exception) {
                throw MergeException("MediaMuxer could not finish the merged file", e)
            }
            muxerStarted = false
            report()
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { out.delete() }
            throw e
        } catch (e: MergeException) {
            runCatching { out.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { out.delete() }
            throw MergeException("Merging video and audio failed: ${e.message}", e)
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private data class FoundTrack(val index: Int)

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): FoundTrack? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix)) return FoundTrack(i)
        }
        return null
    }

    private fun durationMsOf(format: MediaFormat): Long {
        if (!format.containsKey(MediaFormat.KEY_DURATION)) return 0
        return format.getLong(MediaFormat.KEY_DURATION) / 1000
    }

    /** The shorter valid stream duration in microseconds, or [Long.MAX_VALUE] when neither track reports one. Samples past it are not written. */
    private fun minDurationUs(videoFormat: MediaFormat, audioFormat: MediaFormat): Long {
        val videoUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) videoFormat.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE
        val audioUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) audioFormat.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE
        return minOf(videoUs, audioUs).takeIf { it > 0 } ?: Long.MAX_VALUE
    }

    /** The codec string [planMerge] understands, from a track format's MIME type. */
    private fun codecOf(format: MediaFormat): String? = when (format.getString(MediaFormat.KEY_MIME)) {
        "video/avc" -> "avc1"
        "video/hevc" -> "hvc1"
        "video/x-vnd.on2.vp9" -> "vp09"
        "video/x-vnd.on2.vp8" -> "vp08"
        "video/av01" -> "av01"
        "audio/mp4a-latm" -> "mp4a"
        "audio/opus" -> "opus"
        "audio/vorbis" -> "vorbis"
        "audio/mpeg" -> "mp3"
        else -> null
    }

    private suspend fun copyTrack(
        extractor: MediaExtractor,
        trackIndex: Int,
        muxer: MediaMuxer,
        muxerTrack: Int,
        maxTimeUs: Long,
        copied: LongArray,
        totalBytes: Long,
        onProgress: (Float) -> Unit,
        cancel: CancellationSignal,
    ): Int {
        extractor.selectTrack(trackIndex)
        val buffer = java.nio.ByteBuffer.allocate(BUFFER_SIZE)
        val info = MediaCodec.BufferInfo()
        var samples = 0
        while (true) {
            if (cancel.isCanceled) throw kotlinx.coroutines.CancellationException("Merge cancelled")
            if (samples % 64 == 0) currentCoroutineContext().ensureActive()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val presentationTimeUs = extractor.sampleTime
            if (presentationTimeUs > maxTimeUs) break
            val bufferFlags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_SYNC_FRAME else 0
            info.set(0, size, presentationTimeUs, bufferFlags)
            muxer.writeSampleData(muxerTrack, buffer, info)
            copied[0] += size
            samples++
            if (totalBytes > 0) onProgress((copied[0].toFloat() / totalBytes).coerceIn(0f, 1f))
            extractor.advance()
        }
        extractor.unselectTrack(trackIndex)
        return samples
    }

    private companion object {
        const val BUFFER_SIZE = 1024 * 1024
    }
}

/**
 * Checks a merged file before its source tracks are deleted: it must
 * exist, be non-empty, contain both a video and an audio track, and —
 * when [expectedDurationMs] is known and the video track reports a
 * duration — its duration must be within 1 second of the expected
 * one. Any doubt returns false; the caller keeps the sources and
 * fails the download instead of deleting good tracks for a bad merge.
 * The "missing file" and "empty file" cases return false without
 * touching MediaExtractor, so they are testable on the JVM.
 */
fun verifyMergedOutput(file: File, expectedDurationMs: Long): Boolean {
    if (!file.exists() || file.length() <= 0) return false
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.path)
        var hasVideo = false
        var hasAudio = false
        var videoDurationMs: Long? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) {
                hasVideo = true
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    videoDurationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000
                }
            }
            if (mime.startsWith("audio/")) hasAudio = true
        }
        if (!hasVideo || !hasAudio) return false
        val duration = videoDurationMs
        if (expectedDurationMs > 0 && duration != null && abs(duration - expectedDurationMs) > 1000) return false
        return true
    } catch (e: Exception) {
        return false
    } finally {
        runCatching { extractor.release() }
    }
}
