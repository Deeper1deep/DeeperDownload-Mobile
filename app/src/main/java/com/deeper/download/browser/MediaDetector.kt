package com.deeper.download.browser

import com.deeper.download.core.FileNames
import com.deeper.download.core.ImageSizes
import com.deeper.download.core.PlaylistSiblings
import com.deeper.download.core.YoutubeUrls
import org.json.JSONArray
import org.json.JSONObject

enum class MediaKind { VIDEO, AUDIO, IMAGE, STREAM, FILE }

/** Where an entry came from. A player's own source is the best sign of "the" video of a page. */
enum class MediaSource(val rank: Int) { PLAYER(3), REQUEST(2), PERFORMANCE(2), LINK(1), META(0) }

/** A file or stream the page offers. [label] is a readable name for the list. */
data class DetectedMedia(
    val url: String,
    val kind: MediaKind,
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val source: MediaSource = MediaSource.REQUEST,
    /** The type the page declared (`<source type>`), when it said one. Not verified; the probe has the final word. */
    val mime: String? = null,
    /** Length the player reported, in whole seconds; 0 when unknown. */
    val durationSeconds: Int = 0,
)

/** Works out what a web address is, from the address alone. */
object MediaClassifier {
    private val VIDEO = setOf("mp4", "m4v", "webm", "mkv", "mov", "avi", "3gp", "flv")
    private val AUDIO = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "weba")
    private val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
    /** DASH manifests are streams, not segments (D11): the sheet routes them to `resolveStream`, which reports them as unsupported — DASH downloading is out of scope. */
    private val STREAM = setOf("m3u8", "mpd")
    private val FILE = setOf(
        "zip", "rar", "7z", "tar", "gz", "apk", "pdf", "epub", "iso", "torrent",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt",
    )

    /** Pieces of a stream. They are never offered one by one. (`mpd` is not here: a DASH manifest is a stream, see [STREAM].) */
    private val SEGMENT_EXT = setOf("ts", "m4s", "cmfv", "cmfa")
    private val SEGMENT_NAME = Regex("""(^|[-_./])(seg|segment|chunk|frag|fragment)[-_]?\d+""", RegexOption.IGNORE_CASE)

    fun extensionOf(url: String): String =
        pathOf(url).substringAfterLast('/').substringAfterLast('.', "").lowercase().takeIf { it.length in 1..5 } ?: ""

    fun pathOf(url: String): String = url.substringBefore('#').substringBefore('?')

    fun isSegment(url: String): Boolean {
        val ext = extensionOf(url)
        if (ext in SEGMENT_EXT) return true
        val name = pathOf(url).substringAfterLast('/')
        return SEGMENT_NAME.containsMatchIn(name) && (ext in AUDIO || ext in VIDEO || ext.isEmpty())
    }

    /** What a request address looks like, or null for things that are not media (scripts, pages, segments...). */
    fun fromRequest(url: String): MediaKind? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        if (isSegment(url)) return null
        val ext = extensionOf(url)
        return when {
            ext in STREAM -> MediaKind.STREAM
            ext in VIDEO -> MediaKind.VIDEO
            ext in AUDIO -> MediaKind.AUDIO
            ext in FILE -> MediaKind.FILE
            else -> mimeParam(url)?.let { fromMime(it) }
        }
    }

    fun fromMime(mime: String): MediaKind? {
        val m = mime.substringBefore(';').trim().lowercase()
        return when {
            m == "application/vnd.apple.mpegurl" || m == "application/x-mpegurl" || m == "audio/mpegurl" ||
                m == "audio/x-mpegurl" || m == "application/dash+xml" -> MediaKind.STREAM
            m.startsWith("video/") -> MediaKind.VIDEO
            m.startsWith("audio/") -> MediaKind.AUDIO
            else -> null
        }
    }

    fun isImageAddress(url: String): Boolean = extensionOf(url) in IMAGE

    /**
     * Some video hosts put the type in the address: `...?mime=video%2Fmp4`.
     * The key match is case-insensitive (D12) and only the first matching
     * pair is honoured, as before. No other query key is guessed from:
     * an address with an opaque path and no extension stays unclassified
     * until a probe reclassifies it from the response.
     */
    private fun mimeParam(url: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val key = pair.substringBefore('=')
            if (key.equals("mime", ignoreCase = true) || key.equals("mimetype", ignoreCase = true)) {
                return runCatching { java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
            }
        }
        return null
    }
}

/** One thing the page script found in the page. */
data class PageMedia(val url: String, val source: String, val width: Int, val height: Int, val mime: String? = null, val duration: Int = 0)

object PageScan {
    /** Smallest picture worth listing; smaller ones are icons and tracking dots. */
    const val MIN_IMAGE_SIDE = 200

    /**
     * Run inside the page. Returns a JSON string with a list of `{u, s, w, h}`; s is video, audio, img, link, cover or meta.
     * Only attribute reads: the script never executes page-supplied code. A `blob:` playback address is never
     * reported as a download address (D10) — it becomes a `blob` marker with an empty address instead, so the
     * sheet can say the video plays in the page player rather than showing nothing at all. An `https:`
     * `<source>` next to a blob `currentSrc` is still listed, as before.
     */
    const val SCRIPT = """(function(){var r=[];
function add(u,s,w,h,t,d){if(u&&/^https?:/i.test(u)&&r.length<400)r.push({u:u,s:s,w:w|0,h:h|0,t:t||'',d:(d&&isFinite(d))?Math.round(d):0})}
document.querySelectorAll('video').forEach(function(e){var s=e.currentSrc||e.src;if(s&&/^blob:/i.test(s)||(!s&&e.srcObject))r.push({u:'',s:'blob',w:0,h:0});else add(s,'video',e.videoWidth,e.videoHeight,'',e.duration);
e.querySelectorAll('source').forEach(function(x){add(x.src,'video',e.videoWidth,e.videoHeight,x.type,e.duration)})});
document.querySelectorAll('audio').forEach(function(e){add(e.currentSrc||e.src,'audio',0,0,'',e.duration);
e.querySelectorAll('source').forEach(function(x){add(x.src,'audio',0,0,x.type,e.duration)})});
document.querySelectorAll('img').forEach(function(e){if(e.complete)add(e.currentSrc||e.src,'img',e.naturalWidth,e.naturalHeight)});
document.querySelectorAll('a[href]').forEach(function(e){add(e.href,'link',0,0)});
document.querySelectorAll('link[rel=preload][as=video],link[rel=preload][as=audio],link[rel=alternate][type^="video"],link[rel=alternate][type^="audio"],link[rel=alternate][type$="mpegurl"],link[rel=alternate][type$="dash+xml"]').forEach(function(e){add(e.href,'meta',0,0,e.type)});
document.querySelectorAll('iframe[src]').forEach(function(e){add(e.src,'frame',0,0)});
document.querySelectorAll('meta[property^="og:video"],meta[property^="og:audio"],meta[property="og:image"],meta[name="twitter:player:stream"]').forEach(function(e){
var p=e.getAttribute('property')||'';add(e.content,p.indexOf('image')>0?'cover':'meta',0,0,'')});
document.querySelectorAll('script[type="application/ld+json"]').forEach(function(e){try{(function w(o,n){if(!o||n>6||typeof o!=='object')return;if(Array.isArray(o)){o.forEach(function(x){w(x,n+1)});return}
if(typeof o.contentUrl==='string')add(o.contentUrl,'meta',0,0,o.encodingFormat);for(var k in o){if(o[k]&&typeof o[k]==='object')w(o[k],n+1)}})(JSON.parse(e.textContent),0)}catch(x){}});
try{performance.getEntriesByType('resource').slice(-250).forEach(function(e){if(/^(video|audio|fetch|xmlhttprequest|other)$/.test(e.initiatorType))add(e.name,'perf',0,0,'')})}catch(x){}
return JSON.stringify(r)})()"""

    /** `evaluateJavascript` hands back the JSON string wrapped in quotes and escaped once more. */
    fun parse(raw: String?): List<PageMedia> {
        if (raw.isNullOrBlank() || raw == "null") return emptyList()
        return try {
            val inner = org.json.JSONTokener(raw).nextValue()
            val arr = JSONArray(if (inner is String) inner else raw)
            (0 until arr.length()).mapNotNull { i ->
                val o: JSONObject = arr.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("u")
                // The `blob` marker carries no address by design (D10); it is kept so the collector can record
                // that a page player is playing something with no direct address.
                if (u.isEmpty()) {
                    if (o.optString("s") == "blob") PageMedia("", "blob", 0, 0) else null
                } else {
                    PageMedia(u, o.optString("s"), o.optInt("w"), o.optInt("h"), o.optString("t").ifBlank { null }, o.optInt("d"))
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/** Chooses what to show from everything detected. Pure, so it is tested without a phone. */
object MediaPicker {
    fun pick(items: List<DetectedMedia>): List<DetectedMedia> {
        // A YouTube video entry is the page's own video: it is always the
        // main entry and is never dropped in favour of a captured request
        // or playlist address, whatever arrived first.
        val youTube = items.firstOrNull {
            YoutubeUrls.isYouTubeVideoUrl(it.url) && (it.kind == MediaKind.VIDEO || it.kind == MediaKind.STREAM)
        }
        val videoLike = items.filter { (it.kind == MediaKind.STREAM || it.kind == MediaKind.VIDEO) && it.source != MediaSource.LINK }
        val shown: List<DetectedMedia> = if (videoLike.isNotEmpty()) {
            // The player's own video wins; a stream beats a plain file; otherwise the biggest picture.
            val main = youTube ?: videoLike.withIndex().maxWith(
                compareBy<IndexedValue<DetectedMedia>> { (if (it.value.source == MediaSource.PLAYER) 2 else 0) + (if (it.value.kind == MediaKind.STREAM) 1 else 0) }
                    .thenBy { it.value.height }
                    .thenByDescending { it.index },
            ).value
            // A REQUEST audio entry is its own row next to the main video (D38): a podcast episode or separate
            // audio file the page also offers must not be picked away by the video. Images stay suppressed
            // whenever a video/stream exists (pinned behaviour).
            listOf(main) + items.filter {
                it !== main && it.url != main.url && it.kind != MediaKind.IMAGE &&
                    (it.source == MediaSource.LINK || it.kind == MediaKind.FILE ||
                        (it.kind == MediaKind.AUDIO && it.source == MediaSource.REQUEST))
            }
        } else {
            items.filter { it.kind != MediaKind.IMAGE }
        }
        if (shown.isNotEmpty()) return shown.distinctBy { it.url }

        // Nothing but pictures: keep one entry per picture, the biggest.
        return items.filter { it.kind == MediaKind.IMAGE }
            .groupBy { ImageSizes.sameImageKey(it.url) }
            .values.map { group -> group.maxByOrNull { it.width.toLong() * it.height } ?: group.first() }
    }
}

/**
 * Keeps the media found on the current page: from requests the page makes, and from what is in the page.
 * The same file reached with different tokens in its address is listed once.
 */
class MediaCollector(private val max: Int = 40) {
    private val found = LinkedHashMap<String, DetectedMedia>()
    private val hidden = HashSet<String>()

    /**
     * True when the page scan saw a `<video>` playing from a `blob:` address with no direct address
     * to offer (D10). The sheet shows its distinct "playing in the page player" state for this
     * instead of an empty list. Reset by [clear], together with the entries.
     */
    var hasBlobOnlyPlayer: Boolean = false
        private set

    /** Everything found, minus what is hidden: by quality playlists read from a master, or by sitting next to a master. */
    val items: List<DetectedMedia>
        get() {
            val siblings = PlaylistSiblings.hiddenUrls(found.values.filter { it.kind == MediaKind.STREAM }.map { it.url })
            return found.values.filter { keyOf(it.url) !in hidden && it.url !in siblings }
        }

    /** What the sheet shows: one main video or stream, deliberate links, and pictures only as a last resort. */
    val listed: List<DetectedMedia> get() = MediaPicker.pick(items)

    fun clear() {
        found.clear()
        hidden.clear()
        hasBlobOnlyPlayer = false
    }

    /** A request the page made. Returns true when the list changed. */
    fun addRequest(url: String): Boolean {
        val kind = MediaClassifier.fromRequest(url) ?: return false
        return put(DetectedMedia(url, kind, labelFor(url, null)))
    }

    /**
     * An entry the app itself worked out (a YouTube video page, whose
     * streams no request or page scan can see). Returns true when the list changed.
     */
    fun addDetected(media: DetectedMedia): Boolean = put(media)

    /** Things found inside the page. Returns true when the list changed. */
    fun addPage(items: List<PageMedia>, pageTitle: String?): Boolean {
        var changed = false
        for (m in items) {
            // A `blob:` playback address (or the scan's `blob` marker) is never an entry: blob URLs
            // must never reach a download attempt (D10). It only records that the page player is
            // playing something with no direct address.
            if (m.source == "blob" || m.url.startsWith("blob:", ignoreCase = true)) {
                if (!hasBlobOnlyPlayer) {
                    hasBlobOnlyPlayer = true
                    changed = true
                }
                continue
            }
            val detected = fromPage(m, pageTitle) ?: continue
            if (put(detected)) changed = true
        }
        return changed
    }

    /** Hides addresses that belong to a stream already listed (its quality playlists). */
    fun hide(urls: Collection<String>) {
        urls.forEach { hidden += keyOf(it) }
    }

    private fun fromPage(m: PageMedia, pageTitle: String?): DetectedMedia? {
        // Defence in depth for D10: only http(s) addresses ever become entries, whatever a scan reports.
        if (!m.url.startsWith("http://") && !m.url.startsWith("https://")) return null
        if (MediaClassifier.isSegment(m.url)) return null
        val fromAddress = MediaClassifier.fromRequest(m.url)
        return when (m.source) {
            "video" -> DetectedMedia(m.url, fromAddress ?: MediaKind.VIDEO, labelFor(m.url, pageTitle), m.width, m.height, MediaSource.PLAYER, m.mime, m.duration)
            "audio" -> DetectedMedia(m.url, fromAddress ?: MediaKind.AUDIO, labelFor(m.url, pageTitle), source = MediaSource.PLAYER, mime = m.mime, durationSeconds = m.duration)
            // A player embedded from a supported site is offered as that site's own video page.
            "frame" -> YoutubeUrls.videoId(m.url)?.let {
                DetectedMedia(YoutubeUrls.canonicalWatchUrl(it), MediaKind.VIDEO, labelFor(YoutubeUrls.canonicalWatchUrl(it), pageTitle), source = MediaSource.PLAYER)
            }
            // Found by the page's own network log: a script fetched it (a manifest, a file) without any tag.
            "perf" -> fromAddress?.let { DetectedMedia(m.url, it, labelFor(m.url, pageTitle), source = MediaSource.PERFORMANCE) }
            "img" -> {
                if (m.width < PageScan.MIN_IMAGE_SIDE || m.height < PageScan.MIN_IMAGE_SIDE) return null
                DetectedMedia(m.url, MediaKind.IMAGE, labelFor(m.url, null), m.width, m.height)
            }
            // The page's own preview picture; it has no size to check.
            "cover" -> DetectedMedia(m.url, MediaKind.IMAGE, labelFor(m.url, pageTitle), source = MediaSource.META)
            "link" -> fromAddress?.let { DetectedMedia(m.url, it, labelFor(m.url, null), source = MediaSource.LINK) }
            "meta" -> (fromAddress ?: m.mime?.let { MediaClassifier.fromMime(it) })?.let { DetectedMedia(m.url, it, labelFor(m.url, null), source = MediaSource.META, mime = m.mime) }
            else -> null
        }
    }

    private fun put(media: DetectedMedia): Boolean {
        val key = keyOf(media.url)
        val existing = found[key]
        if (existing != null) {
            val source = if (media.source.rank > existing.source.rank) media.source else existing.source
            val kind = if (media.source.rank >= existing.source.rank) media.kind else existing.kind
            // The label follows the title, not the first offer: the first
            // offer of a YouTube page often arrives before the page title
            // exists, labelled with the bare host (`m.youtube.com`). A
            // later offer carrying a real title replaces that host label,
            // so the row name, the filename editor and the saved file can
            // agree on the title. A host label never replaces a real one.
            val hostLabel = media.url.substringAfter("://").substringBefore('/')
            val label = when {
                existing.label == hostLabel && media.label != hostLabel -> media.label
                else -> existing.label
            }
            // Last-wins for the same file (D13): a page that re-issues the same path with a new
            // signed token replaces the stale address, so the sheet resolves the fresh URL.
            // The query-stripped key is only the display-dedup key, never the reason to keep
            // an expired address. A replaced entry moves to the end: it was seen most recently.
            val urlChanged = media.url != existing.url
            val height = if (media.height > 0) media.height else existing.height
            val width = if (media.width > 0) media.width else existing.width
            if (!urlChanged && source == existing.source && kind == existing.kind &&
                height == existing.height && width == existing.width && label == existing.label &&
                (media.mime == null || media.mime == existing.mime) &&
                (media.durationSeconds == 0 || media.durationSeconds == existing.durationSeconds)
            ) {
                return false
            }
            val merged = existing.copy(
                url = media.url, kind = kind, source = source, height = height, width = width, label = label,
                mime = media.mime ?: existing.mime, durationSeconds = if (media.durationSeconds > 0) media.durationSeconds else existing.durationSeconds,
            )
            if (urlChanged) {
                found.remove(key)
            }
            found[key] = merged
            return true
        }
        if (found.size >= max) return false
        found[key] = media
        return true
    }

    private fun labelFor(url: String, pageTitle: String?): String {
        val name = FileNames.fromUrl(url)
        if (name != null && name.length > 3) return name
        return pageTitle?.takeIf { it.isNotBlank() }?.let { FileNames.sanitize(it) } ?: url.substringAfter("://").substringBefore('/')
    }

    companion object {
        /** Two addresses with the same host and path are the same file even when their tokens differ. */
        fun keyOf(url: String): String {
            val noFragment = url.substringBefore('#')
            val path = MediaClassifier.pathOf(noFragment)
            return if (MediaClassifier.extensionOf(path).isNotEmpty()) path else noFragment
        }
    }
}

/** Text shown for a detected item. Never includes a query string, so tokens in addresses stay out of the screen and logs. */
object MediaDisplay {
    /** `host/path` without scheme, query or fragment, shortened in the middle when long. */
    fun safeUrl(url: String, max: Int = 60): String {
        val bare = url.substringAfter("://").substringBefore('#').substringBefore('?')
        if (bare.length <= max) return bare
        val keep = (max - 1) / 2
        return bare.take(keep) + "…" + bare.takeLast(max - 1 - keep)
    }

    /** Short format name: HLS, DASH, or the file extension; empty when unknown. */
    fun format(url: String, kind: MediaKind, mime: String?): String {
        val ext = MediaClassifier.extensionOf(url)
        val m = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return when {
            ext == "m3u8" || m.endsWith("mpegurl") -> "HLS"
            ext == "mpd" || m == "application/dash+xml" -> "DASH"
            ext.isNotEmpty() -> ext.uppercase()
            m.contains('/') -> m.substringAfter('/').substringAfter("x-").uppercase()
            else -> ""
        }
    }
}
