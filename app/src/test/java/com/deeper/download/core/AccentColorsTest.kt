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
            )
            for (value in values) {
                assertEquals(0xFFL, value ushr 24)
            }
        }
    }
}
