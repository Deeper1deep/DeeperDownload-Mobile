package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressLogicTest {
    @Test
    fun basicPercents() {
        assertEquals(0, progressPercent(0, 100))
        assertEquals(25, progressPercent(25, 100))
        assertEquals(50, progressPercent(50, 100))
        assertEquals(99, progressPercent(99, 100))
        assertEquals(100, progressPercent(100, 100))
        assertEquals(33, progressPercent(1, 3))
        assertEquals(66, progressPercent(2, 3))
    }

    @Test
    fun unknownOrZeroTotalIsZero() {
        assertEquals(0, progressPercent(0, 0))
        assertEquals(0, progressPercent(50, 0))
        assertEquals(0, progressPercent(50, -100))
    }

    @Test
    fun downloadedAboveTotalClampsTo100() {
        assertEquals(100, progressPercent(101, 100))
        assertEquals(100, progressPercent(1_000_000, 100))
    }

    @Test
    fun negativeDownloadedIsZero() {
        assertEquals(0, progressPercent(-5, 100))
    }

    @Test
    fun hugeValuesDoNotOverflow() {
        // Exact floor arithmetic: MAX_VALUE / 2 is just *under* half of MAX_VALUE,
        // so it is 49, and one byte more tips it to exactly 50.
        assertEquals(49, progressPercent(Long.MAX_VALUE / 2, Long.MAX_VALUE))
        assertEquals(50, progressPercent(Long.MAX_VALUE / 2 + 1, Long.MAX_VALUE))
        assertEquals(100, progressPercent(Long.MAX_VALUE, Long.MAX_VALUE))
        // Just under 1% floors to 0, and one byte short of complete is 99, not 100.
        assertEquals(0, progressPercent(Long.MAX_VALUE / 100, Long.MAX_VALUE))
        assertEquals(99, progressPercent(Long.MAX_VALUE - 1, Long.MAX_VALUE))
    }

    @Test
    fun resumableWhenAllConditionsHold() {
        assertTrue(isResumable("bytes", hasValidator = true, totalKnown = true))
        assertTrue(isResumable("Bytes", hasValidator = true, totalKnown = true))
        assertTrue(isResumable(" BYTES ", hasValidator = true, totalKnown = true))
    }

    @Test
    fun notResumableWithoutByteRanges() {
        assertFalse(isResumable("none", hasValidator = true, totalKnown = true))
        assertFalse(isResumable("", hasValidator = true, totalKnown = true))
        assertFalse(isResumable(null, hasValidator = true, totalKnown = true))
        assertFalse(isResumable("bytes, none", hasValidator = true, totalKnown = true))
    }

    @Test
    fun notResumableWithoutValidatorOrTotal() {
        assertFalse(isResumable("bytes", hasValidator = false, totalKnown = true))
        assertFalse(isResumable("bytes", hasValidator = true, totalKnown = false))
        assertFalse(isResumable("bytes", hasValidator = false, totalKnown = false))
    }
}
