package com.deeper.download.engine

import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.ExtractorContext
import com.deeper.download.core.RequestContext
import com.deeper.download.core.RequestContextProvider
import com.deeper.download.core.YouTubeFormats
import com.deeper.download.core.YouTubeStreamOption
import com.deeper.download.core.YoutubeUrls
import com.deeper.download.core.audioBitrateBps
import com.deeper.download.core.fpsOf
import com.deeper.download.core.videoBitrateBps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

/** A video YouTube will not hand over without signing in, or at all. */
class YouTubeUnavailableException(val reason: Reason, cause: Throwable? = null) :
    Exception("YouTube video unavailable: $reason", cause) {
    enum class Reason { AGE_RESTRICTED, PRIVATE, PAID, GEO_BLOCKED, SIGN_IN_REQUIRED, NOT_FOUND }
}

/** Total time allowed for one extraction before the caller abandons it (D35). Extraction is a blocking call, so the timeout cannot interrupt the extractor's own thread — it abandons waiting for the result instead. */
const val EXTRACTION_TIMEOUT_MS = 60_000L

/**
 * Runs a blocking extraction on a detached I/O scope and abandons waiting
 * for it after [timeoutMs] (D35): cancelling the caller's coroutine does
 * not abort the extractor's synchronous HTTP calls, and a hung InnerTube
 * call must not hang the sheet or Add-Link flow. The abandoned call keeps
 * running until the client's own timeouts end it; [ExtractorContext]
 * is cleared by `runWith`'s `finally` on that thread when it finishes,
 * and the discarded result is never used. Throws [java.io.IOException]
 * on timeout so callers map it to a network failure like any other.
 */
internal suspend fun YouTubeStreamSource.fetchBounded(url: String, timeoutMs: Long = EXTRACTION_TIMEOUT_MS): ExtractedYouTubeVideo {
    val scope = CoroutineScope(Io.dispatcher + SupervisorJob())
    val deferred = scope.async { fetch(url) }
    try {
        return withTimeout(timeoutMs) { deferred.await() }
    } catch (e: TimeoutCancellationException) {
        deferred.cancel()
        throw java.io.IOException("Extraction timed out", e)
    } finally {
        scope.cancel()
    }
}

/**
 * Turns a YouTube link into [ExtractedYouTubeVideo]. A blocking network
 * call: callers run it on the I/O threads. Throws [java.io.IOException]
 * for network failures, [YouTubeUnavailableException] when the video
 * cannot be watched anonymously, and
 * [org.schabi.newpipe.extractor.exceptions.ExtractionException] when the
 * page cannot be parsed (YouTube changed its layout, or the extractor is
 * out of date).
 */
interface YouTubeStreamSource {
    fun fetch(url: String): ExtractedYouTubeVideo
}

/** Initialises NewPipe's static state exactly once, on the app's HTTP client. */
internal object NewPipeRuntime {
    @Volatile
    private var initialized = false

    fun ensure(client: OkHttpClient) {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(NewPipeDownloader(client))
                initialized = true
            }
        }
    }
}

/** The real source: NewPipe Extractor v0.27.1 over the app's OkHttp client. */
class NewPipeYouTubeSource(
    private val client: OkHttpClient,
    /** The live browser context (User-Agent, incognito flag); null when there is no browser session, e.g. in tests. */
    private val contextProvider: RequestContextProvider? = null,
) : YouTubeStreamSource {

    override fun fetch(url: String): ExtractedYouTubeVideo {
        NewPipeRuntime.ensure(client)
        // Whatever form the link arrived in (Shorts, youtu.be, a watch URL
        // carrying playlist/index parameters from the WebView), the
        // extractor is always given the one canonical watch address, and
        // that same address is the Referer for its requests. Callers
        // canonicalize too, so a fake source in tests can observe it; this
        // is the defence for any future caller that forgets.
        val canonicalUrl = YoutubeUrls.videoId(url)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: url
        val snapshot = contextProvider?.current
        val scoped = RequestContext(
            pageUrl = canonicalUrl,
            userAgent = snapshot?.userAgent,
            incognito = snapshot?.incognito ?: false,
            sendOrigin = false,
        )
        return ExtractorContext.runWith(scoped) { fetchScoped(canonicalUrl) }
    }

    private fun fetchScoped(url: String): ExtractedYouTubeVideo {
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, url)
        } catch (e: AgeRestrictedContentException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.AGE_RESTRICTED, e)
        } catch (e: PrivateContentException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.PRIVATE, e)
        } catch (e: PaidContentException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.PAID, e)
        } catch (e: GeographicRestrictionException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.GEO_BLOCKED, e)
        } catch (e: SignInConfirmNotBotException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.SIGN_IN_REQUIRED, e)
        } catch (e: ReCaptchaException) {
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.SIGN_IN_REQUIRED, e)
        } catch (e: ContentNotAvailableException) {
            // After the specific subclasses above: anything else the
            // extractor reports as unavailable (deleted, unlisted-but-gone).
            throw YouTubeUnavailableException(YouTubeUnavailableException.Reason.NOT_FOUND, e)
        }
        val isLive = info.streamType == StreamType.LIVE_STREAM ||
            info.streamType == StreamType.AUDIO_LIVE_STREAM
        // POST_LIVE_* means "just ended, not yet encoded": a finished
        // replay, not an ongoing broadcast. It is recorded, never used
        // to reject — a replay with streams and a duration downloads.
        val isPostLive = info.streamType == StreamType.POST_LIVE_STREAM ||
            info.streamType == StreamType.POST_LIVE_AUDIO_STREAM
        // Picture-only streams (the adaptive formats) are where YouTube keeps its 720p-and-up
        // pictures; the muxed list holds at most one low-quality file. Both are read, so the
        // picture-only ones can be joined with a sound stream after download.
        val rawVideo = info.videoStreams + info.videoOnlyStreams
        val rawAudio = info.audioStreams
        val video = ExtractedYouTubeVideo(
            title = info.name.takeIf { it.isNotBlank() },
            durationSeconds = info.duration,
            isLive = isLive,
            videoStreams = rawVideo.mapNotNull { videoOption(it) },
            audioStreams = rawAudio.mapNotNull { audioOption(it) },
            hlsUrl = info.hlsUrl.takeIf { it.isNotBlank() },
            isPostLive = isPostLive,
            rawVideoStreams = rawVideo.size,
            rawAudioStreams = rawAudio.size,
            dashVideoStreams = rawVideo.count { it.deliveryMethod == DeliveryMethod.DASH },
            dashAudioStreams = rawAudio.count { it.deliveryMethod == DeliveryMethod.DASH },
            nonProgressiveVideoStreams = rawVideo.count { it.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP && it.deliveryMethod != DeliveryMethod.DASH },
            nonProgressiveAudioStreams = rawAudio.count { it.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP && it.deliveryMethod != DeliveryMethod.DASH },
        )
        logExtraction(video, rawBitratesBelow1000(rawVideo, rawAudio))
        return video
    }

    /**
     * Only progressive (plain file) streams can go through the download
     * engine. DASH entries are left out: the app parses DASH manifests but
     * has no DASH downloader, and the extractor's DASH manifest address is
     * not offered either.
     */
    private fun videoOption(stream: VideoStream): YouTubeStreamOption? {
        if (!stream.isUrl() || stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return null
        val format = stream.format
        return YouTubeStreamOption(
            url = stream.content,
            mimeType = format?.mimeType,
            extension = extensionFor(format, stream.format?.mimeType, isAudio = false),
            height = YouTubeFormats.heightOf(stream.resolution),
            bitrate = videoBitrateBps(stream.bitrate),
            isVideoOnly = stream.isVideoOnly(),
            fps = fpsOf(stream.fps),
            codec = stream.codec?.takeIf { it.isNotBlank() },
        )
    }

    private fun audioOption(stream: AudioStream): YouTubeStreamOption? {
        if (!stream.isUrl() || stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return null
        val format = stream.format
        // The precise `bitrate` field (bits per second, from the player
        // response) wins. `averageBitrate` is the ItagItem table value in
        // kilobits per second (itag 251 → 160, 140 → 128) and must be
        // normalised, never used raw: using it raw made every audio
        // stream label itself `1 kbps` and its size estimate ~1000× too
        // small. See audioBitrateBps.
        val bitrate = audioBitrateBps(stream.bitrate, stream.averageBitrate)
        return YouTubeStreamOption(
            url = stream.content,
            mimeType = format?.mimeType,
            extension = extensionFor(format, format?.mimeType, isAudio = true),
            height = 0,
            bitrate = bitrate,
            isVideoOnly = false,
        )
    }

    /**
     * The extraction diagnostic, in the one fixed format. Counts and
     * bitrate-parsing facts only: no URL, cookie, header, token or
     * signed parameter is ever logged. Guarded so the Android log stub
     * in JVM unit tests cannot fail a caller that never extracts.
     */
    internal fun logExtraction(video: ExtractedYouTubeVideo, rawBitratesBelow1000: Int = 0) {
        val presentation = YouTubeFormats.presentation(video)
        runCatching {
            android.util.Log.d(
                "YouTubeExtractor",
                "YouTubeExtractor: completed / videoStreamsReturned=${video.rawVideoStreams} / audioStreamsReturned=${video.rawAudioStreams} / progressive=${video.videoStreams.size + video.audioStreams.size} / dash=${video.dashVideoStreams + video.dashAudioStreams} / hls=${if (video.hlsUrl.isNullOrBlank()) 0 else 1} / rejectedCandidates=${presentation.rejectedCount} / validatedVideo=${presentation.validatedVideo} / validatedAudio=${presentation.validatedAudio} / mediaItemsAdded=${if (presentation.hasDownloadable || presentation.hlsUrl != null) 1 else 0} / bitrateNormalisedBelow1000=$rawBitratesBelow1000 / rejectedByCategory=${presentation.rejectedByCategory}",
            )
        }
    }

    /** Raw extractor bitrates below 1000: kilobits-scale table values that the mapping scales to bits per second. Counts only, never values with URLs. */
    private fun rawBitratesBelow1000(rawVideo: List<VideoStream>, rawAudio: List<AudioStream>): Int {
        var count = 0
        for (stream in rawVideo) if (stream.bitrate in 1..999) count++
        for (stream in rawAudio) {
            val raw = if (stream.bitrate > 0) stream.bitrate else stream.averageBitrate
            if (raw in 1..999) count++
        }
        return count
    }

    private fun extensionFor(format: MediaFormat?, mime: String?, isAudio: Boolean): String {
        when (format) {
            MediaFormat.MPEG_4 -> return "mp4"
            MediaFormat.WEBM -> return if (isAudio) "weba" else "webm"
            MediaFormat.M4A -> return "m4a"
            MediaFormat.OPUS -> return "opus"
            MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> return "weba"
            MediaFormat.MP3 -> return "mp3"
            MediaFormat.OGG -> return "ogg"
            else -> Unit
        }
        return when (mime?.lowercase()?.substringBefore(';')?.trim()) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "audio/mp4" -> "m4a"
            "audio/webm" -> "weba"
            "audio/opus" -> "opus"
            "audio/mpeg" -> "mp3"
            "audio/ogg" -> "ogg"
            else -> if (isAudio) "m4a" else "mp4"
        }
    }
}
