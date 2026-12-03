package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentColorsTest {

    @Test
    fun everyPresetResolvesById() {
        for (preset in ACCENT_PRESETS) {
            assertEquals(preset, accentPreset(preset.id))
            assertTrue(isAccentId(preset.id))
        }
    }

    @Test
    fun defaultMeansNoPreset() {
        assertNull(accentPreset(DEFAULT_ACCENT_ID))
        assertTrue(isAccentId(DEFAULT_ACCENT_ID))
    }

    @Test
    fun unknownValuesFallBackSafely() {
        assertNull(accentPreset("chartreuse"))
        assertNull(accentPreset(null))
        assertNull(accentPreset(""))
        assertFalse(isAccentId("chartreuse"))
        assertFalse(isAccentId(null))
    }

    @Test
    fun presetCountAndUniqueIds() {
        assertTrue(ACCENT_PRESETS.size in 6..8)
        assertEquals(ACCENT_PRESETS.size, ACCENT_PRESETS.map { it.id }.toSet().size)
    }

    @Test
    fun allColoursAreOpaqueArgb() {
        for (preset in ACCENT_PRESETS) {
            val values = listOf(
                preset.primaryLight, preset.primaryDark,
                preset.containerLight, preset.containerDark,
                preset.onContainerLight, preset.onContainerDark,
                preset.secondaryLight, preset.secondaryDark,
                preset.secondaryContainerLight, preset.secondaryContainerDark,
                preset.infoLight, preset.infoDark,
            )
            for (value in values) {
                assertEquals(0xFFL, value ushr 24)
            }
        }
    }

    @Test
    fun secondaryAndInfoFollowTheAccent() {
        for (preset in ACCENT_PRESETS) {
            assertTrue(preset.secondaryLight != preset.primaryLight)
            assertTrue(preset.secondaryDark != preset.primaryDark)
            assertTrue(preset.infoLight != preset.secondaryLight)
        }
        // Different accents must not collapse to the same secondary tone.
        assertEquals(ACCENT_PRESETS.size, ACCENT_PRESETS.map { it.secondaryLight }.toSet().size)
        assertEquals(ACCENT_PRESETS.size, ACCENT_PRESETS.map { it.secondaryDark }.toSet().size)
    }

    @Test
    fun derivedTonesStayReadable() {
        val lightSurface = 0xFFFFFFFFL
        val darkSurface = 0xFF111C2EL
        for (preset in ACCENT_PRESETS) {
            assertTrue(preset.id, contrast(preset.secondaryLight, lightSurface) >= 4.5)
            assertTrue(preset.id, contrast(preset.secondaryDark, darkSurface) >= 4.5)
            assertTrue(preset.id, contrast(preset.infoLight, lightSurface) >= 4.5)
            assertTrue(preset.id, contrast(preset.infoDark, darkSurface) >= 4.5)
            assertTrue(preset.id, contrast(preset.secondaryLight, preset.secondaryContainerLight) >= 3.0)
            assertTrue(preset.id, contrast(preset.secondaryDark, preset.secondaryContainerDark) >= 3.0)
        }
    }

    private fun luminance(argb: Long): Double {
        fun lin(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
    }

    private fun contrast(a: Long, b: Long): Double {
        val hi = maxOf(luminance(a), luminance(b))
        val lo = minOf(luminance(a), luminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }
}
