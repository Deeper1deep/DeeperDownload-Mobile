package com.deeper.download.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val MAX_FILE_NAME_LENGTH = 120
private const val FALLBACK_FILE_NAME = "download"

/** Characters that cannot appear in a file name, plus all control characters. */
private val ILLEGAL_CHARS = Regex("""[/\\:*?"<>|\u0000-\u001F\u007F]""")
private val REPEATED_SPACES = Regex(""" +""")

/**
 * Windows reserved device names: a file called `CON.mp4` or `COM1` cannot be
 * created on some filesystems, so the stem is prefixed with `_` instead.
 * Only the exact stem counts (`CONSOLE` is fine).
 */
private val RESERVED_STEMS = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
)

/**
 * The single sanitization rule for every download name in the app (P3):
 * [FileNames.sanitize] delegates to [sanitizeFileName], and every
 * pre-download edit, engine add, and rename goes through the helpers in
 * this file. There is no second sanitizer.
 *
 * - The characters `/ \ : * ? " < > |` and all control characters are **removed**
 *   (not replaced).
 * - Repeated spaces collapse into one; spaces and dots are trimmed from both ends,
 *   so `..`, `/`, and `\` can never produce path traversal.
 * - A reserved device stem (`CON`, `PRN`, `COM1`, …) is prefixed with `_`.
 * - Arabic and other Unicode letters are kept as they are.
 * - If nothing usable is left, the result is `"download"`.
 * - Names longer than 120 characters are cut to 120, keeping the extension
 *   (the last dot suffix, when it is short enough to be one).
 */
fun sanitizeFileName(name: String): String {
    val cleaned = cleanFileName(name)
    return cleaned.ifEmpty { FALLBACK_FILE_NAME }
}

/**
 * [sanitizeFileName] without the fallback: "" when nothing usable is left.
 * Callers that need to know whether a name carried any usable content
 * (the timestamp fallback in [resolvedDownloadName]) use this; callers
 * that need a displayable name use [sanitizeFileName].
 */
fun cleanFileName(name: String): String {
    var s = name.replace(ILLEGAL_CHARS, "")
    s = s.replace(REPEATED_SPACES, " ").trim().trim('.', ' ')
    if (s.isEmpty()) return ""
    val firstDot = s.indexOf('.')
    val stem = if (firstDot > 0) s.substring(0, firstDot) else s
    if (stem.uppercase(Locale.US) in RESERVED_STEMS) s = "_$s"
    if (s.length > MAX_FILE_NAME_LENGTH) {
        val dot = s.lastIndexOf('.')
        val ext = if (dot > 0 && s.length - dot <= 10) s.substring(dot) else ""
        s = s.take(MAX_FILE_NAME_LENGTH - ext.length).trimEnd('.', ' ') + ext
    }
    return s
}

/**
 * Returns [name] unchanged when it is not in [existing]; otherwise inserts
 * `" (1)"`, `" (2)"`, … before the extension until the name is free
 * (`video.mp4` → `video (1).mp4`). The first free number wins, so gaps are filled.
 * Names are compared exactly (case-sensitive) unless [ignoreCase] is true —
 * the engine passes true, because the destination filesystems treat
 * `Video.mp4` and `video.mp4` as the same file. [name] is expected to be
 * sanitized already — see [sanitizeFileName].
 */
fun uniqueFileName(name: String, existing: Set<String>, ignoreCase: Boolean = false): String {
    fun taken(candidate: String): Boolean =
        if (ignoreCase) existing.any { it.equals(candidate, ignoreCase = true) } else candidate in existing
    if (!taken(name)) return name
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = "$base ($n)$ext"
        if (!taken(candidate)) return candidate
        n++
    }
}

/** The extension-like suffix of [name] (1–5 letters/digits after the last dot), or "" when there is none. */
private fun extensionSuffix(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return ""
    val suffix = name.substring(dot + 1)
    return if (suffix.length in 1..5 && suffix.all { it.isLetterOrDigit() }) suffix else ""
}

/** [name] with one trailing extension-like suffix removed (`Movie.mp4` → `Movie`); dotted titles that are not extensions keep their dots. */
private fun stripExtensionLikeSuffix(name: String): String {
    if (extensionSuffix(name).isEmpty()) return name
    return name.substring(0, name.lastIndexOf('.')).trimEnd()
}

/**
 * [name] sanitized with exactly one [correctExtension] at the end: a typed
 * extension is stripped and the correct one is re-appended, so a typed
 * `video.txt` for an MP4 becomes `video.mp4` and `video.mp4.mp4` becomes
 * `video.mp4` — never a duplicated or format-misrepresenting extension.
 * An empty [correctExtension] keeps the name extensionless. Returns "" when
 * [name] carries nothing usable, so callers can fall back (see
 * [prepareEditedName]); the extension itself is lowercased.
 */
fun withCorrectExtension(name: String, correctExtension: String): String {
    var base = cleanFileName(name)
    if (base.isEmpty()) return ""
    base = stripExtensionLikeSuffix(base)
    val ext = correctExtension.trim().trimStart('.').lowercase(Locale.US)
    if (ext.isNotEmpty()) {
        while (base.endsWith(".$ext", ignoreCase = true)) {
            base = base.dropLast(ext.length + 1).trimEnd()
        }
    }
    if (base.isEmpty()) return ""
    val extPart = if (ext.isEmpty()) "" else ".$ext"
    val room = MAX_FILE_NAME_LENGTH - extPart.length
    if (base.length > room) base = base.take(room.coerceAtLeast(1)).trimEnd('.', ' ')
    if (base.isEmpty()) return ""
    return "$base$extPart"
}

/**
 * A name the engine may store for a candidate it resolved itself: the
 * candidate name sanitized by the one rule, keeping its own extension.
 * A name with nothing usable becomes `"download"`.
 */
fun sanitizedCandidateName(name: String): String {
    // An extension-only name (".mp4") keeps its extension under the fallback name.
    val rawName = name.replace(ILLEGAL_CHARS, "").trim()
    if (rawName.startsWith(".")) {
        val rest = rawName.trimStart('.')
        if (rest.length in 1..5 && rest.all { it.isLetterOrDigit() }) return "$FALLBACK_FILE_NAME.${rest.lowercase(Locale.US)}"
    }
    val cleaned = cleanFileName(name)
    if (cleaned.isEmpty()) return FALLBACK_FILE_NAME
    val ext = extensionSuffix(cleaned)
    if (ext.isEmpty()) return cleaned
    // An extension-only name (`mp4`) corrects to nothing: fall back with its extension kept.
    return withCorrectExtension(cleaned, ext).ifEmpty { "$FALLBACK_FILE_NAME.$ext" }
}

/**
 * The single entry point for a user-edited name (media sheet, Add-Link,
 * engine `add`): sanitize the typed text, strip any typed extension and
 * re-append [correctExtension], and uniquify against [existingNames].
 * When the typed text has nothing usable, [fallbackName] (the name the
 * download would have had) is used instead; when that is unusable too,
 * the timestamp fallback fires. The corrected name is what the UI shows
 * back to the user and what the engine stores.
 */
fun prepareEditedName(
    typed: String?,
    correctExtension: String,
    existingNames: Set<String> = emptySet(),
    fallbackName: String? = null,
): String {
    val candidates = listOfNotNull(typed, fallbackName)
    for (candidate in candidates) {
        val cleaned = withCorrectExtension(cleanFileName(candidate), correctExtension)
        if (cleaned.isEmpty()) continue
        val stem = cleaned.substringBeforeLast('.', "").trim()
        if (correctExtension.isNotBlank() && stem.isEmpty()) continue
        return uniqueFileName(cleaned, existingNames)
    }
    return timestampFallbackName(correctExtension, System.currentTimeMillis(), existingNames)
}

/** The `video-YYYYMMDD-HHMMSS` stem for [nowMillis] (UTC, so tests are deterministic). */
private fun timestampStem(nowMillis: Long): String {
    val format = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return "video-" + format.format(Date(nowMillis))
}

/**
 * The timestamp fallback: `video-20261204-225811.mp4`. It fires only when
 * no better name exists — see [resolvedDownloadName] — never alongside a
 * usable title or URL filename.
 */
fun timestampFallbackName(
    extension: String,
    nowMillis: Long,
    existingNames: Set<String> = emptySet(),
): String {
    val ext = extension.trim().trimStart('.')
    val name = if (ext.isEmpty()) timestampStem(nowMillis) else "${timestampStem(nowMillis)}.$ext"
    return uniqueFileName(name, existingNames)
}

/**
 * The mandated default-name priority, in order: extracted video title →
 * media metadata title → meaningful URL filename → timestamp fallback.
 * [sources] is that ordered list (later entries may be null/blank); the
 * first source with usable content wins, with [qualifier] (a quality
 * label) appended before the extension and the result uniquified against
 * [existingNames]. The timestamp fallback fires only when every source
 * is blank or carries nothing usable.
 */
fun resolvedDownloadName(
    sources: List<String?>,
    extension: String,
    qualifier: String? = null,
    existingNames: Set<String> = emptySet(),
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val qualifierPart = qualifier?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
    val ext = extension.trim().trimStart('.')
    val extPart = if (ext.isEmpty()) "" else ".$ext"
    for (source in sources) {
        val cleaned = source?.let { cleanFileName(it) } ?: continue
        if (cleaned.isEmpty()) continue
        var base = stripExtensionLikeSuffix(cleaned)
        if (base.isEmpty()) continue
        val room = MAX_FILE_NAME_LENGTH - qualifierPart.length - extPart.length
        if (base.length > room) base = base.take(room.coerceAtLeast(1)).trimEnd('.', ' ')
        if (base.isEmpty()) continue
        return uniqueFileName("$base$qualifierPart$extPart", existingNames)
    }
    var base = timestampStem(nowMillis)
    val room = MAX_FILE_NAME_LENGTH - qualifierPart.length - extPart.length
    if (base.length > room) base = base.take(room.coerceAtLeast(1)).trimEnd('.', ' ')
    return uniqueFileName("$base$qualifierPart$extPart", existingNames)
}

/**
 * The meaningful filename from a URL's last path segment, cleaned by the
 * one rule, or null when the URL has no usable segment. Used as the third
 * source in [resolvedDownloadName]; opaque CDN paths still yield their
 * segment, which the caller only uses when no title exists.
 */
fun urlFileName(url: String): String? =
    FileNames.fromUrl(url)?.let { cleanFileName(it) }?.takeIf { it.isNotEmpty() }
