package com.deeper.download.engine

import android.os.Build
import com.deeper.download.core.ExtractedYouTubeVideo
import com.deeper.download.core.YouTubeQualityList
import com.deeper.download.core.YoutubeUrls

/** A stored quality key that no fresh extraction offers any more. The download must fail as `quality_gone`, never silently downgrade to another quality. */
class QualityGoneException(val key: String, val pageUrl: String) :
    Exception("Quality '$key' is no longer offered for $pageUrl")

/** Fresh URLs for one stored quality, from a fresh extraction. [audioUrl] is null for combined and audio-only options. */
data class ResolvedQuality(val videoUrl: String, val audioUrl: String?)

/**
 * Re-resolves one stored quality key to fresh stream URLs, without
 * using the extraction cache.
 *
 * The key is URL-independent (see [YouTubeQualityList.stableKeyFor]),
 * so a fresh extraction rebuilds the quality list and the key is
 * matched against the rebuilt rows. The caller must [forget] the
 * cached result first — this function calls [forget] itself before
 * fetching, so a stale cached extraction can never satisfy it.
 *
 * Matching: the exact key first, then the AV1 alternative key (the
 * same key with ` AV1` added or removed), for qualities saved before
 * or after the AV1 row existed. Anything else is [QualityGoneException]:
 * there is deliberately no fallback to a neighbouring quality.
 *
 * Pure apart from the injected [fetch]/[forget]: [fetch] is the
 * bounded extraction (a suspend function, because extraction is a
 * blocking network call wrapped in [fetchBounded]), [forget] evicts
 * the cache entry. No second refresh system is built here: the engine
 * calls this once, on a 403/410, through its optional resolver hook,
 * and reuses its existing retry policy.
 */
object YouTubeKeyResolver {

    suspend fun resolveKey(
        pageUrl: String,
        key: String,
        fetch: suspend (String) -> ExtractedYouTubeVideo,
        forget: (String) -> Unit,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): ResolvedQuality {
        val canonicalUrl = YoutubeUrls.videoId(pageUrl)?.let { YoutubeUrls.canonicalWatchUrl(it) } ?: pageUrl
        forget(canonicalUrl)
        val video = fetch(canonicalUrl)
        val options = YouTubeQualityList.buildQualityList(video, sdkInt)
        val option = options.firstOrNull { it.sourceKey == key }
            ?: options.firstOrNull { it.sourceKey == YouTubeQualityList.alternateStableKey(key) }
            ?: throw QualityGoneException(key, canonicalUrl)
        return ResolvedQuality(videoUrl = option.url, audioUrl = option.audioUrl)
    }
}
