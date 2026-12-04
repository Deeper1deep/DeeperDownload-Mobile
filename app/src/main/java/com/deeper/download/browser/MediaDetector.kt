package com.deeper.download.browser

import com.deeper.download.core.FileNames
import com.deeper.download.core.ImageSizes
import com.deeper.download.core.PlaylistSiblings
import org.json.JSONArray
import org.json.JSONObject

enum class MediaKind { VIDEO, AUDIO, IMAGE, STREAM, FILE }

/** Where an entry came from. A player's own source is the best sign of "the" video of a page. */
enum class MediaSource(val rank: Int) { PLAYER(3), REQUEST(2), LINK(1), META(0) }

/** A file or stream the page offers. [label] is a readable name for the list. */
data class DetectedMedia(
    val url: String,
    val kind: MediaKind,
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val source: MediaSource = MediaSource.REQUEST,
)

/** Works out what a web address is, from the address alone. */
object MediaClassifier {
    private val VIDEO = setOf("mp4", "m4v", "webm", "mkv", "mov", "avi", "3gp", "flv")
    private val AUDIO = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "weba")
    private val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
    private val STREAM = setOf("m3u8")
    private val FILE = setOf(
        "zip", "rar", "7z", "tar", "gz", "apk", "pdf", "epub", "iso", "torrent",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt",
    )

    /** Pieces of a stream. They are never offered one by one. */
    private val SEGMENT_EXT = setOf("ts", "m4s", "cmfv", "cmfa", "mpd")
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
            m.startsWith("video/") -> MediaKind.VIDEO
            m.startsWith("audio/") -> MediaKind.AUDIO
            m == "application/vnd.apple.mpegurl" || m == "application/x-mpegurl" -> MediaKind.STREAM
            else -> null
        }
    }

    fun isImageAddress(url: String): Boolean = extensionOf(url) in IMAGE

    /** Some video hosts put the type in the address: `...?mime=video%2Fmp4`. */
    private fun mimeParam(url: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val key = pair.substringBefore('=')
            if (key == "mime" || key == "mimetype") {
                return runCatching { java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
            }
        }
        return null
    }
}

/** One thing the page script found in the page. */
data class PageMedia(val url: String, val source: String, val width: Int, val height: Int)

object PageScan {
    /** Smallest picture worth listing; smaller ones are icons and tracking dots. */
    const val MIN_IMAGE_SIDE = 200

    /** Run inside the page. Returns a JSON string with a list of `{u, s, w, h}`; s is video, audio, img, link, cover or meta. */
    const val SCRIPT = """(function(){var r=[];
function add(u,s,w,h){if(u&&/^https?:/i.test(u))r.push({u:u,s:s,w:w|0,h:h|0})}
document.querySelectorAll('video').forEach(function(e){add(e.currentSrc||e.src,'video',e.videoWidth,e.videoHeight);
e.querySelectorAll('source').forEach(function(x){add(x.src,'video',e.videoWidth,e.videoHeight)})});
document.querySelectorAll('audio').forEach(function(e){add(e.currentSrc||e.src,'audio',0,0);
e.querySelectorAll('source').forEach(function(x){add(x.src,'audio',0,0)})});
document.querySelectorAll('img').forEach(function(e){if(e.complete)add(e.currentSrc||e.src,'img',e.naturalWidth,e.naturalHeight)});
document.querySelectorAll('a[href]').forEach(function(e){add(e.href,'link',0,0)});
document.querySelectorAll('meta[property^="og:video"],meta[property^="og:audio"],meta[property="og:image"]').forEach(function(e){
var p=e.getAttribute('property');add(e.content,p.indexOf('image')>0?'cover':'meta',0,0)});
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
                if (u.isEmpty()) null else PageMedia(u, o.optString("s"), o.optInt("w"), o.optInt("h"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/** Chooses what to show from everything detected. Pure, so it is tested without a phone. */
object MediaPicker {
    fun pick(items: List<DetectedMedia>): List<DetectedMedia> {
        val videoLike = items.filter { (it.kind == MediaKind.STREAM || it.kind == MediaKind.VIDEO) && it.source != MediaSource.LINK }
        val shown: List<DetectedMedia> = if (videoLike.isNotEmpty()) {
            // The player's own video wins; a stream beats a plain file; otherwise the biggest picture.
            val main = videoLike.withIndex().maxWith(
                compareBy<IndexedValue<DetectedMedia>> { (if (it.value.source == MediaSource.PLAYER) 2 else 0) + (if (it.value.kind == MediaKind.STREAM) 1 else 0) }
                    .thenBy { it.value.height }
                    .thenByDescending { it.index },
            ).value
            listOf(main) + items.filter { it !== main && it.kind != MediaKind.IMAGE && (it.source == MediaSource.LINK || it.kind == MediaKind.FILE) }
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
        if (MediaClassifier.isSegment(m.url)) return null
        val fromAddress = MediaClassifier.fromRequest(m.url)
        return when (m.source) {
            "video" -> DetectedMedia(m.url, fromAddress ?: MediaKind.VIDEO, labelFor(m.url, pageTitle), m.width, m.height, MediaSource.PLAYER)
            "audio" -> DetectedMedia(m.url, fromAddress ?: MediaKind.AUDIO, labelFor(m.url, pageTitle), source = MediaSource.PLAYER)
            "img" -> {
                if (m.width < PageScan.MIN_IMAGE_SIDE || m.height < PageScan.MIN_IMAGE_SIDE) return null
                DetectedMedia(m.url, MediaKind.IMAGE, labelFor(m.url, null), m.width, m.height)
            }
            // The page's own preview picture; it has no size to check.
            "cover" -> DetectedMedia(m.url, MediaKind.IMAGE, labelFor(m.url, pageTitle), source = MediaSource.META)
            "link" -> fromAddress?.let { DetectedMedia(m.url, it, labelFor(m.url, null), source = MediaSource.LINK) }
            "meta" -> fromAddress?.let { DetectedMedia(m.url, it, labelFor(m.url, null), source = MediaSource.META) }
            else -> null
        }
    }

    private fun put(media: DetectedMedia): Boolean {
        val key = keyOf(media.url)
        val existing = found[key]
        if (existing != null) {
            val source = if (media.source.rank > existing.source.rank) media.source else existing.source
            // Prefer the entry that knows its size.
            if (existing.height == 0 && media.height > 0) {
                found[key] = media.copy(label = existing.label, source = source)
                return true
            }
            if (source != existing.source) {
                found[key] = existing.copy(source = source)
                return true
            }
            return false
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
