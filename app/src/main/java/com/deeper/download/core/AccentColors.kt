package com.deeper.download.core

/**
 * One selectable accent colour: the primary shade and its container shades for
 * the light and dark themes, as ARGB values. Pure data — the theme turns the
 * chosen preset into Compose colours.
 *
 * The secondary and info shades are derived from the primary by default: an
 * analogous hue (+30 / -30 degrees) at a lightness that stays readable on the
 * app's surfaces, so every preset gets a matching set without hand-picking.
 */
data class AccentPreset(
    val id: String,
    val primaryLight: Long,
    val primaryDark: Long,
    val containerLight: Long,
    val containerDark: Long,
    val onContainerLight: Long,
    val onContainerDark: Long,
    val secondaryLight: Long = deriveTone(primaryLight, 30f, 0.85f, 0.28f),
    val secondaryDark: Long = deriveTone(primaryDark, 30f, 0.85f, 0.65f),
    val secondaryContainerLight: Long = deriveTone(primaryLight, 30f, 0.60f, 0.90f, 0.25f, 0.55f),
    val secondaryContainerDark: Long = deriveTone(primaryDark, 30f, 0.60f, 0.22f, 0.25f, 0.55f),
    val infoLight: Long = deriveTone(primaryLight, -30f, 0.85f, 0.30f),
    val infoDark: Long = deriveTone(primaryDark, -30f, 0.85f, 0.68f),
)

/**
 * A tone related to [base]: its hue turned by [hueShift] degrees, its
 * saturation scaled by [satScale] (kept within [minSat]..[maxSat]) and set to
 * [lightness]. Returns an opaque ARGB value.
 */
fun deriveTone(
    base: Long,
    hueShift: Float,
    satScale: Float,
    lightness: Float,
    minSat: Float = 0.35f,
    maxSat: Float = 0.75f,
): Long {
    val r = ((base shr 16) and 0xFF) / 255f
    val g = ((base shr 8) and 0xFF) / 255f
    val b = (base and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val l = (max + min) / 2f
    val s = if (d == 0f) 0f else d / (1f - kotlin.math.abs(2f * l - 1f))
    var h = when {
        d == 0f -> 0f
        max == r -> 60f * (((g - b) / d) % 6f)
        max == g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }
    h = ((h + hueShift) % 360f + 360f) % 360f
    val sat = (s * satScale).coerceIn(minSat, maxSat)
    val c = (1f - kotlin.math.abs(2f * lightness - 1f)) * sat
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = lightness - c / 2f
    val (r1, g1, b1) = when ((h / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255).toLong()
    return 0xFF000000L or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
}

/** The stored value that means "no accent chosen — use the palette's own primary". */
const val DEFAULT_ACCENT_ID = "default"

/** The preset accents, next to the default. Seven presets plus the default. */
val ACCENT_PRESETS: List<AccentPreset> = listOf(
    AccentPreset("teal", 0xFF00796B, 0xFF4DB6AC, 0xFFD2ECE9, 0xFF14453F, 0xFF00332C, 0xFFCDEEE9),
    AccentPreset("green", 0xFF2E7D32, 0xFF66BB6A, 0xFFD7EDD8, 0xFF1B3A1E, 0xFF0E3313, 0xFFD3EDD4),
    AccentPreset("purple", 0xFF6A3EC9, 0xFFA685FF, 0xFFE7DEFF, 0xFF322058, 0xFF2A1066, 0xFFE9E2FF),
    AccentPreset("pink", 0xFFC2185B, 0xFFF06292, 0xFFFBDCE9, 0xFF571633, 0xFF5E0B30, 0xFFFCE0EC),
    AccentPreset("orange", 0xFFB84A00, 0xFFFF9F43, 0xFFFFE3CC, 0xFF5A2E0C, 0xFF5F2A00, 0xFFFFE8D1),
    AccentPreset("red", 0xFFC62828, 0xFFEF5350, 0xFFFBDCDC, 0xFF5A1A1A, 0xFF5E0B0B, 0xFFFCE1E1),
    AccentPreset("indigo", 0xFF3949AB, 0xFF7986CB, 0xFFDCE1F7, 0xFF232A52, 0xFF131A4D, 0xFFE2E6FA),
)

/**
 * The preset for a stored accent id, or null for the default — and null for
 * any unknown value too, so a stale or corrupt setting safely falls back to
 * the palette's own primary colour.
 */
fun accentPreset(id: String?): AccentPreset? = ACCENT_PRESETS.firstOrNull { it.id == id }

/** True when [id] is a value the accent setting may hold: the default or a preset id. */
fun isAccentId(id: String?): Boolean = id == DEFAULT_ACCENT_ID || accentPreset(id) != null
