package com.deeper.download.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Joins a picture-only MP4 file and a sound-only M4A file into one MP4 with Android's own
 * [MediaMuxer]. Nothing is re-encoded, so it takes seconds and loses no quality. Only H.264 (or
 * other codecs the MP4 muxer accepts) with AAC sound is joined; anything else fails cleanly.
 */
object TrackMerger {
    private const val BUFFER_BYTES = 4 * 1024 * 1024

    /**
     * Which track's next sample goes into the file first, so picture and sound stay interleaved
     * by time. A track with no more samples is passed as [Long.MAX_VALUE].
     */
    internal fun videoGoesFirst(videoTimeUs: Long, audioTimeUs: Long): Boolean = videoTimeUs <= audioTimeUs

    /**
     * True when Android's own muxer can take this pair: an H.264 picture with AAC sound. Anything
     * else (VP9, AV1, Opus, WebM) is joined by ffmpeg instead.
     */
    fun canJoinNatively(video: File, audio: File): Boolean {
        fun mime(file: File, prefix: String): String? {
            val x = MediaExtractor()
            return try {
                x.setDataSource(file.absolutePath)
                (0 until x.trackCount).map { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
                    .firstOrNull { it.startsWith(prefix) }
            } catch (e: Exception) {
                null
            } finally {
                runCatching { x.release() }
            }
        }
        return mime(video, "video/") == "video/avc" && mime(audio, "audio/") == "audio/mp4a-latm"
    }

    /** @param isActive polled between samples; return false to stop (the download was paused or removed). */
    fun merge(video: File, audio: File, out: File, isActive: () -> Boolean) {
        val videoIn = MediaExtractor()
        val audioIn = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            videoIn.setDataSource(video.absolutePath)
            audioIn.setDataSource(audio.absolutePath)
            val vTrack = firstTrack(videoIn, "video/")
            val aTrack = firstTrack(audioIn, "audio/")
            if (vTrack < 0 || aTrack < 0) throw MergeException("a track is missing")
            videoIn.selectTrack(vTrack)
            audioIn.selectTrack(aTrack)
            val vFormat = videoIn.getTrackFormat(vTrack)
            val aFormat = audioIn.getTrackFormat(aTrack)

            out.delete()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (vFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(vFormat.getInteger(MediaFormat.KEY_ROTATION))
            }
            val vOut = muxer.addTrack(vFormat)
            val aOut = muxer.addTrack(aFormat)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocateDirect(BUFFER_BYTES)
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!isActive()) throw MergeException("stopped")
                val vTime = videoIn.sampleTime.takeIf { it >= 0 } ?: Long.MAX_VALUE
                val aTime = audioIn.sampleTime.takeIf { it >= 0 } ?: Long.MAX_VALUE
                if (vTime == Long.MAX_VALUE && aTime == Long.MAX_VALUE) break
                val useVideo = videoGoesFirst(vTime, aTime)
                val source = if (useVideo) videoIn else audioIn
                buffer.clear()
                val size = source.readSampleData(buffer, 0)
                if (size < 0) {
                    // This track ended early; the loop ends when both are done.
                    source.unselectTrack(if (useVideo) vTrack else aTrack)
                    continue
                }
                val key = source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, source.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(if (useVideo) vOut else aOut, buffer, info)
                source.advance()
            }
        } catch (e: MergeException) {
            out.delete()
            throw e
        } catch (e: Exception) {
            out.delete()
            throw MergeException(e.message ?: "joining failed", e)
        } finally {
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoIn.release() }
            runCatching { audioIn.release() }
        }
        if (!out.isFile || out.length() == 0L) throw MergeException("the joined file is empty")
    }

    /** True when every track of [input] is H.264/H.265 picture or AAC sound, which Android's MP4 muxer takes as it is. */
    fun canRemuxNatively(input: File): Boolean {
        val x = MediaExtractor()
        return try {
            x.setDataSource(input.absolutePath)
            x.trackCount > 0 && (0 until x.trackCount).all {
                x.getTrackFormat(it).getString(MediaFormat.KEY_MIME) in NATIVE_MIMES
            }
        } catch (e: Exception) {
            false
        } finally {
            runCatching { x.release() }
        }
    }

    /**
     * Copies all tracks of [input] (a transport stream or fragmented MP4 written piece by piece) into
     * a proper MP4 at [out] with Android's own muxer. Nothing is re-encoded.
     * @param isActive polled between samples; return false to stop.
     */
    fun remux(input: File, out: File, isActive: () -> Boolean) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor.setDataSource(input.absolutePath)
            if (extractor.trackCount == 0) throw MergeException("no tracks")
            out.delete()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val mapped = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.containsKey(MediaFormat.KEY_ROTATION) && format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
                }
                mapped[i] = muxer.addTrack(format)
                extractor.selectTrack(i)
            }
            muxer.start()
            started = true
            val buffer = ByteBuffer.allocateDirect(BUFFER_BYTES)
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!isActive()) throw MergeException("stopped")
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val track = mapped[extractor.sampleTrackIndex] ?: break
                val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, extractor.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, buffer, info)
                extractor.advance()
            }
        } catch (e: MergeException) {
            out.delete()
            throw e
        } catch (e: Exception) {
            out.delete()
            throw MergeException(e.message ?: "copying failed", e)
        } finally {
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
        if (!out.isFile || out.length() == 0L) throw MergeException("the file is empty")
    }

    private val NATIVE_MIMES = setOf("video/avc", "video/hevc", "audio/mp4a-latm")

    private fun firstTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }
}
