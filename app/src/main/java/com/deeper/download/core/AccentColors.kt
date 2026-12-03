package com.deeper.download.core

/**
 * One selectable accent colour: the primary shade and its container shades for
 * the light and dark themes, as ARGB values. Pure data — the theme turns the
 * chosen preset into Compose colours.
 */
data class AccentPreset(
    val id: String,
    val primaryLight: Long,
    val primaryDark: Long,
    val containerLight: Long,
    val containerDark: Long,
    val onContainerLight: Long,
    val onContainerDark: Long,
)

/** The stored value that means "no accent chosen — use the palette's own primary". */
const val DEFAULT_ACCENT_ID = "default"

/** The preset accents, next to the default. Seven presets plus the default. */
val ACCENT_PRESETS: List<AccentPreset> = listOf(
    AccentPreset("teal", 0xFF00796B, 0xFF4DB6AC, 0xFFD2ECE9, 0xFF14453F, 0xFF00332C, 0xFFCDEEE9),
    AccentPreset("green", 0xFF2E7D32, 0xFF66BB6A, 0xFFD7EDD8, 0xFF1B3A1E, 0xFF0E3313, 0xFFD3EDD4),
    AccentPreset("purple", 0xFF6A3EC9, 0xFFA685FF, 0xFFE7DEFF, 0xFF322058, 0xFF2A1066, 0xFFE9E2FF),
    AccentPreset("pink", 0xFFC2185B, 0xFFF06292, 0xFFFBDCE9, 0xFF571633, 0xFF5E0B30, 0xFFFCE0EC),
    AccentPreset("orange", 0xFFD35400, 0xFFFF9F43, 0xFFFFE3CC, 0xFF5A2E0C, 0xFF5F2A00, 0xFFFFE8D1),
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
