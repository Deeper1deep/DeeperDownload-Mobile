package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLogicTest {
    @Test
    fun resumeIgnoresStartAndEnd() {
        assertEquals(0L, PlaybackLogic.resumeStartMs(3_000L, 600_000L))
        assertEquals(120_000L, PlaybackLogic.resumeStartMs(120_000L, 600_000L))
        assertEquals(0L, PlaybackLogic.resumeStartMs(595_000L, 600_000L))
    }

    @Test
    fun shortFilesAreNotRemembered() {
        assertFalse(PlaybackLogic.shouldRemember(30_000L))
        assertTrue(PlaybackLogic.shouldRemember(60_000L))
    }

    @Test
    fun seekStaysInsideTheFile() {
        assertEquals(0L, PlaybackLogic.seekTarget(4_000L, -10_000L, 100_000L))
        assertEquals(100_000L, PlaybackLogic.seekTarget(95_000L, 10_000L, 100_000L))
        assertEquals(25_000L, PlaybackLogic.seekTarget(15_000L, 10_000L, 100_000L))
    }

    @Test
    fun clockFormats() {
        assertEquals("0:09", PlaybackLogic.clock(9_000L))
        assertEquals("3:05", PlaybackLogic.clock(185_000L))
        assertEquals("1:02:09", PlaybackLogic.clock(3_729_000L))
        assertEquals("0:00", PlaybackLogic.clock(-5L))
    }

    @Test
    fun speedLabelsAndCycle() {
        assertEquals("1x", PlaybackLogic.speedLabel(1f))
        assertEquals("1.5x", PlaybackLogic.speedLabel(1.5f))
        assertEquals(1.25f, PlaybackLogic.nextSpeed(1f), 0.0001f)
        assertEquals(0.5f, PlaybackLogic.nextSpeed(2f), 0.0001f)
    }

    @Test
    fun onlyVideoAndAudioArePlayable() {
        assertTrue(PlaybackLogic.isPlayable(FileCategory.VIDEO))
        assertTrue(PlaybackLogic.isPlayable(FileCategory.AUDIO))
        assertFalse(PlaybackLogic.isPlayable(FileCategory.DOCUMENT))
    }
}
