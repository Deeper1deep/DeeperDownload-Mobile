package com.deeper.download.core


/**
 * A parsed DASH (MPEG-DASH, .mpd) manifest. Only the first Period is
 * expanded into representations; [periodCount] reports how many the
 * manifest has, so callers know when they are looking at a partial view.
 */
data class DashManifest(
    val periodCount: Int,
    /** mediaPresentationDuration, when the manifest states it. */
    val durationSeconds: Double?,
    val minBufferTimeSeconds: Double?,
    val videos: List<DashRepresentation>,
    val audios: List<DashRepresentation>,
    /** `type="dynamic"`: a live presentation whose segment list keeps changing. */
    val isLive: Boolean = false,
)

/** One Representation of the first Period, with everything inherited from its AdaptationSet and Period already applied. */
data class DashRepresentation(
    val id: String?,
    /** Bits per second; 0 when the manifest does not say. */
    val bandwidth: Long,
    val codecs: String?,
    val mimeType: String?,
    val width: Int?,
    val height: Int?,
    /** Audio language (the AdaptationSet's or Representation's `lang`), null for video or when unstated. */
    val language: String?,
    /** The representation's BaseURL chain, resolved against the manifest URL — the manifest URL itself when no BaseURL appears anywhere. */
    val baseUrl: String?,
    val segments: DashSegmentInfo,
    /** The representation is marked with ContentProtection (DRM). */
    val isProtected: Boolean = false,
)

/** How a representation's segments are addressed. */
sealed interface DashSegmentInfo {
    /** No segment element anywhere: a single-file representation (its [DashRepresentation.baseUrl] is the media). */
    data object None : DashSegmentInfo

    /** SegmentTemplate addressing, at AdaptationSet or Representation level. Templates are kept raw; expand them with [expandDashTemplate] and resolve against the representation's baseUrl. */
    data class Template(
        val mediaTemplate: String?,
        val initializationTemplate: String?,
        /** Segment duration in [timescale] units, when stated without a timeline. */
        val durationUnits: Long?,
        val timescale: Long,
        val startNumber: Int,
        val presentationTimeOffset: Long,
        val timeline: List<DashTimelineEntry>,
    ) : DashSegmentInfo

    /** SegmentList addressing: concrete segment URLs, already resolved against the representation's baseUrl. */
    data class SegmentList(
        val initializationUrl: String?,
        val segments: List<DashSegmentUrl>,
        /** Byte range of the initialization segment, when it is part of a larger file. */
        val initializationRange: String? = null,
    ) : DashSegmentInfo

    /** SegmentBase addressing: one media file (the representation's baseUrl) plus an optional separate initialization segment. */
    data class SegmentBase(
        val initializationUrl: String?,
    ) : DashSegmentInfo
}

/** One `S` element of a SegmentTimeline, with its start time resolved (entries without `t` continue from the previous one). */
data class DashTimelineEntry(
    val startTime: Long,
    val duration: Long,
    /** How many *additional* times the segment repeats; -1 means "until the next S or the period end" in the source. */
    val repeat: Int,
)

/** One SegmentURL of a SegmentList. */
data class DashSegmentUrl(
    val mediaUrl: String?,
    val mediaRange: String?,
)

// ---- Parsing ----

private class XmlParseException : Exception()

/** A minimal XML element: the parser below produces these. */
private class XmlElement(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlElement>,
    /** The element's own text (entity-decoded, CDATA included), not its children's. */
    val text: String,
)

/**
 * A small, safe XML parser for manifests — deliberately not javax.xml or
 * XmlPullParser. The platform XML parsers are stubbed in JVM unit tests
 * (the same reason this project feeds tests a real org.json), so a parser
 * that only uses the Kotlin standard library behaves identically in tests,
 * in CI and on the device. It accepts the XML a manifest uses (elements,
 * quoted attributes, text, CDATA, comments, processing instructions) and
 * rejects everything else; DOCTYPE is skipped whole and entities are only
 * the five predefined ones plus numeric references, so there is no DTD and
 * no XXE surface at all.
 */
private const val MAX_DEPTH = 64

private class XmlParser(private val s: String) {
    private var i = 0

    fun parseDocument(): XmlElement? = try {
        skipMisc()
        val root = parseElement()
        skipMisc()
        root
    } catch (e: XmlParseException) {
        null
    }

    private fun skipMisc() {
        while (true) {
            skipWhitespace()
            when {
                s.startsWith("<?", i) -> advancePast("?>")
                s.startsWith("<!--", i) -> advancePast("-->")
                s.startsWith("<!DOCTYPE", i) -> skipDoctype()
                s.startsWith("<!", i) -> advancePast(">")
                else -> return
            }
        }
    }

    private fun skipWhitespace() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    private fun advancePast(marker: String) {
        val end = s.indexOf(marker, i)
        if (end < 0) throw XmlParseException()
        i = end + marker.length
    }

    private fun skipDoctype() {
        var j = i + "<!DOCTYPE".length
        var depth = 0
        while (j < s.length) {
            when (s[j]) {
                '[' -> depth++
                ']' -> depth--
                '>' -> if (depth <= 0) {
                    i = j + 1
                    return
                }
            }
            j++
        }
        throw XmlParseException()
    }

    private var depth = 0

    private fun parseNested(): XmlElement {
        if (++depth > MAX_DEPTH) throw XmlParseException()
        return parseElement().also { depth-- }
    }

    private fun parseElement(): XmlElement {
        expect('<')
        if (i >= s.length || s[i] == '/' || s[i] == '?' || s[i] == '!') throw XmlParseException()
        val name = readName()
        val attributes = LinkedHashMap<String, String>()
        while (true) {
            skipWhitespace()
            if (i >= s.length) throw XmlParseException()
            when (s[i]) {
                '/' -> {
                    i++
                    expect('>')
                    return XmlElement(name, attributes, emptyList(), "")
                }
                '>' -> {
                    i++
                    break
                }
                else -> {
                    val attrName = readName()
                    skipWhitespace()
                    expect('=')
                    skipWhitespace()
                    if (i >= s.length || (s[i] != '"' && s[i] != '\'')) throw XmlParseException()
                    val quote = s[i]
                    i++
                    val valueStart = i
                    val valueEnd = s.indexOf(quote, i)
                    if (valueEnd < 0) throw XmlParseException()
                    attributes[attrName] = decodeEntities(s.substring(valueStart, valueEnd))
                    i = valueEnd + 1
                }
            }
        }
        val children = ArrayList<XmlElement>()
        val text = StringBuilder()
        while (true) {
            if (i >= s.length) throw XmlParseException()
            when {
                s.startsWith("</", i) -> {
                    i += 2
                    val close = readName()
                    skipWhitespace()
                    expect('>')
                    if (close != name) throw XmlParseException()
                    return XmlElement(name, attributes, children, text.toString())
                }
                s.startsWith("<!--", i) -> advancePast("-->")
                s.startsWith("<![CDATA[", i) -> {
                    val end = s.indexOf("]]>", i)
                    if (end < 0) throw XmlParseException()
                    text.append(s, i + 9, end)
                    i = end + 3
                }
                s.startsWith("<?", i) -> advancePast("?>")
                s[i] == '<' -> children += parseNested()
                else -> {
                    val textStart = i
                    while (i < s.length && s[i] != '<') i++
                    text.append(decodeEntities(s.substring(textStart, i)))
                }
            }
        }
    }

    private fun readName(): String {
        val start = i
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-' || s[i] == '.' || s[i] == ':')) i++
        if (i == start) throw XmlParseException()
        return s.substring(start, i)
    }

    private fun expect(ch: Char) {
        if (i >= s.length || s[i] != ch) throw XmlParseException()
        i++
    }

    private fun decodeEntities(value: String): String {
        if ('&' !in value) return value
        val out = StringBuilder()
        var j = 0
        while (j < value.length) {
            val ch = value[j]
            if (ch != '&') {
                out.append(ch)
                j++
                continue
            }
            val semi = value.indexOf(';', j)
            if (semi < 0 || semi - j > 10) {
                out.append(ch)
                j++
                continue
            }
            val entity = value.substring(j + 1, semi)
            val decoded: Char? = when (entity) {
                "amp" -> '&'
                "lt" -> '<'
                "gt" -> '>'
                "quot" -> '"'
                "apos" -> '\''
                else -> when {
                    entity.startsWith("#x") || entity.startsWith("#X") ->
                        entity.drop(2).toIntOrNull(16)?.let { if (it in 0..0xFFFF) it.toChar() else null }
                    entity.startsWith("#") ->
                        entity.drop(1).toIntOrNull()?.let { if (it in 0..0xFFFF) it.toChar() else null }
                    else -> null
                }
            }
            if (decoded == null) {
                out.append(ch)
                j++
            } else {
                out.append(decoded)
                j = semi + 1
            }
        }
        return out.toString()
    }
}

private fun localName(element: XmlElement): String = element.name.substringAfter(':')

private fun childrenNamed(node: XmlElement, name: String): List<XmlElement> =
    node.children.filter { localName(it) == name }

private fun firstNamed(node: XmlElement, name: String): XmlElement? = childrenNamed(node, name).firstOrNull()

private fun attr(element: XmlElement, name: String): String? =
    element.attributes[name]?.takeIf { it.isNotEmpty() }

/** The text of every direct BaseURL child, in order. */
private fun baseUrlsOf(element: XmlElement): List<String> =
    childrenNamed(element, "BaseURL").map { it.text.trim() }.filter { it.isNotEmpty() }

/** Resolves [ref] against [base] like a browser would; falls back to [ref] itself when that fails. */
private fun resolveDashUrl(base: String?, ref: String): String {
    if (base == null) return ref
    return runCatching { java.net.URI(base).resolve(ref).toString() }.getOrDefault(ref)
}

private fun resolveChain(start: String?, refs: List<String>): String? =
    refs.fold(start) { acc, ref -> resolveDashUrl(acc, ref) }

private val ISO_DURATION_REGEX =
    Regex("""^P(?:(\d+(?:\.\d+)?)D)?(?:T(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?)?$""")

/** An ISO-8601 duration ("PT1H2M3.5S", "P0DT0H45M0S") as seconds, or null when unparseable. */
fun parseIsoDurationSeconds(value: String?): Double? {
    if (value.isNullOrBlank()) return null
    val match = ISO_DURATION_REGEX.matchEntire(value.trim()) ?: return null
    val (days, hours, minutes, seconds) = match.destructured
    fun part(s: String) = if (s.isEmpty()) 0.0 else s.toDouble()
    return part(days) * 86400 + part(hours) * 3600 + part(minutes) * 60 + part(seconds)
}

/**
 * The segment addressing in force. [levels] go from the most specific (Representation) to the least
 * (Period). The most specific level that has any segment element decides the kind; attributes that
 * it leaves out are inherited from the outer elements of the same kind, as the DASH standard says.
 */
private fun segmentInfoOf(levels: List<XmlElement>, representationBase: String?): DashSegmentInfo? {
    val kinds = listOf("SegmentTemplate", "SegmentList", "SegmentBase")
    val kind = levels.firstNotNullOfOrNull { level -> kinds.firstOrNull { firstNamed(level, it) != null } } ?: return null
    val elements = levels.mapNotNull { firstNamed(it, kind) }
    fun inherited(name: String): String? = elements.firstNotNullOfOrNull { attr(it, name) }
    fun child(name: String): XmlElement? = elements.firstNotNullOfOrNull { firstNamed(it, name) }
    val initialization = child("Initialization")
    val initializationUrl = initialization?.let { attr(it, "sourceURL") }?.let { resolveDashUrl(representationBase, it) }

    return when (kind) {
        "SegmentTemplate" -> {
            val timeline = child("SegmentTimeline")?.let { timelineElement ->
                var nextStart = 0L
                childrenNamed(timelineElement, "S").map { s ->
                    val duration = attr(s, "d")?.toLongOrNull() ?: 0L
                    val repeat = attr(s, "r")?.toIntOrNull() ?: 0
                    val start = attr(s, "t")?.toLongOrNull() ?: nextStart
                    nextStart = if (repeat >= 0) start + duration * (repeat + 1) else start + duration
                    DashTimelineEntry(start, duration, repeat)
                }
            } ?: emptyList()
            DashSegmentInfo.Template(
                mediaTemplate = inherited("media"),
                initializationTemplate = inherited("initialization"),
                durationUnits = inherited("duration")?.toLongOrNull(),
                timescale = inherited("timescale")?.toLongOrNull() ?: 1L,
                startNumber = inherited("startNumber")?.toIntOrNull() ?: 1,
                presentationTimeOffset = inherited("presentationTimeOffset")?.toLongOrNull() ?: 0L,
                timeline = timeline,
            )
        }
        "SegmentList" -> DashSegmentInfo.SegmentList(
            initializationUrl = initializationUrl,
            segments = elements.firstOrNull { childrenNamed(it, "SegmentURL").isNotEmpty() }
                ?.let { childrenNamed(it, "SegmentURL") }.orEmpty()
                .map { segment ->
                    DashSegmentUrl(
                        mediaUrl = attr(segment, "media")?.let { resolveDashUrl(representationBase, it) },
                        mediaRange = attr(segment, "mediaRange"),
                    )
                },
            initializationRange = initialization?.let { attr(it, "range") },
        )
        else -> DashSegmentInfo.SegmentBase(initializationUrl = initializationUrl)
    }
}

/**
 * Parses [xml] as a DASH manifest served from [manifestUrl], using the
 * built-in parser (see [XmlParser] for why). Returns null when the XML is
 * malformed or the root is not an MPD element.
 *
 * Segment information and BaseURLs follow the DASH inheritance rules:
 * Representation beats AdaptationSet beats Period beats MPD, and BaseURLs
 * resolve cumulatively down that chain. Only the first Period's
 * representations are returned.
 */
fun parseDashManifest(xml: String, manifestUrl: String): DashManifest? {
    val root = XmlParser(xml).parseDocument() ?: return null
    if (localName(root) != "MPD") return null

    val periods = childrenNamed(root, "Period")
    val videos = ArrayList<DashRepresentation>()
    val audios = ArrayList<DashRepresentation>()
    val period = periods.firstOrNull()
    if (period != null) {
        val periodBase = resolveChain(resolveChain(manifestUrl, baseUrlsOf(root)), baseUrlsOf(period))
        for (adaptationSet in childrenNamed(period, "AdaptationSet")) {
            val setBase = resolveChain(periodBase, baseUrlsOf(adaptationSet))
            val setKind = attr(adaptationSet, "contentType")
                ?: attr(adaptationSet, "mimeType")?.substringBefore('/')
            val setProtected = firstNamed(adaptationSet, "ContentProtection") != null
            for (representation in childrenNamed(adaptationSet, "Representation")) {
                val mimeType = attr(representation, "mimeType") ?: attr(adaptationSet, "mimeType")
                val kind = mimeType?.substringBefore('/') ?: setKind
                if (kind != "video" && kind != "audio") continue
                val representationBase = resolveChain(setBase, baseUrlsOf(representation))
                val parsed = DashRepresentation(
                    id = attr(representation, "id"),
                    bandwidth = attr(representation, "bandwidth")?.toLongOrNull() ?: 0L,
                    codecs = attr(representation, "codecs") ?: attr(adaptationSet, "codecs"),
                    mimeType = mimeType,
                    width = attr(representation, "width")?.toIntOrNull(),
                    height = attr(representation, "height")?.toIntOrNull(),
                    language = attr(representation, "lang") ?: attr(adaptationSet, "lang"),
                    baseUrl = representationBase,
                    segments = segmentInfoOf(listOf(representation, adaptationSet, period), representationBase) ?: DashSegmentInfo.None,
                    isProtected = setProtected || firstNamed(representation, "ContentProtection") != null,
                )
                if (kind == "video") videos += parsed else audios += parsed
            }
        }
    }
    return DashManifest(
        periodCount = periods.size,
        durationSeconds = parseIsoDurationSeconds(attr(root, "mediaPresentationDuration"))
            ?: period?.let { parseIsoDurationSeconds(attr(it, "duration")) },
        minBufferTimeSeconds = parseIsoDurationSeconds(attr(root, "minBufferTime")),
        videos = videos,
        audios = audios,
        isLive = attr(root, "type") == "dynamic",
    )
}

// ---- Template expansion and selection ----

private val TEMPLATE_FORMAT = Regex("""%0(\d+)d""")

private fun formatTemplateNumber(value: Long, format: String): String {
    val match = TEMPLATE_FORMAT.matchEntire(format) ?: return value.toString()
    return value.toString().padStart(match.groupValues[1].toInt(), '0')
}

/**
 * Expands a SegmentTemplate media/initialization template: `$$` is a
 * literal dollar sign; `$RepresentationID$`, `$Number$`, `$Time$` and
 * `$Bandwidth$` take the given values, with an optional printf-style width
 * (`$Number%05d$`). Identifiers without a value are left as they are.
 */
fun expandDashTemplate(
    template: String,
    representationId: String? = null,
    number: Long? = null,
    time: Long? = null,
    bandwidth: Long? = null,
): String {
    val out = StringBuilder()
    var i = 0
    while (i < template.length) {
        val ch = template[i]
        if (ch != '$') {
            out.append(ch)
            i++
            continue
        }
        if (i + 1 < template.length && template[i + 1] == '$') {
            out.append('$')
            i += 2
            continue
        }
        val end = template.indexOf('$', i + 1)
        if (end < 0) {
            out.append(ch)
            i++
            continue
        }
        val token = template.substring(i + 1, end)
        val name = token.takeWhile { it.isLetter() }
        val format = token.drop(name.length)
        val value = when (name) {
            "RepresentationID" -> representationId
            "Number" -> number?.let { formatTemplateNumber(it, format) }
            "Time" -> time?.let { formatTemplateNumber(it, format) }
            "Bandwidth" -> bandwidth?.let { formatTemplateNumber(it, format) }
            else -> null
        }
        if (value == null) out.append(template, i, end + 1) else out.append(value)
        i = end + 1
    }
    return out.toString()
}

/**
 * Picks the video and audio to download for a target [maxHeight]: the
 * highest-bandwidth video that is not taller than [maxHeight] (when every
 * video is taller, the shortest one — the closest available), and the
 * highest-bandwidth audio, preferring [preferredAudioLanguage] when given
 * and present. Either side is null when the manifest has none.
 */
fun pickBestVideoAndAudio(
    manifest: DashManifest,
    maxHeight: Int,
    preferredAudioLanguage: String? = null,
): Pair<DashRepresentation?, DashRepresentation?> {
    val video = manifest.videos
        .filter { (it.height ?: Int.MAX_VALUE) <= maxHeight }
        .maxByOrNull { it.bandwidth }
        ?: manifest.videos.minByOrNull { it.height ?: Int.MAX_VALUE }
    val preferred = preferredAudioLanguage?.let { language ->
        manifest.audios
            .filter { it.language?.startsWith(language, ignoreCase = true) == true }
            .maxByOrNull { it.bandwidth }
    }
    val audio = preferred ?: manifest.audios.maxByOrNull { it.bandwidth }
    return video to audio
}
