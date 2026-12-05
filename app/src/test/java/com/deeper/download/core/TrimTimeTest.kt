package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrimTimeTest {
    @Test
    fun parsesSecondsMinutesAndHours() {
        assertEquals(90_000L, parseTrimTime("90"))
        assertEquals(90_000L, parseTrimTime("1:30"))
        assertEquals(3_723_000L, parseTrimTime("1:02:03"))
        assertEquals(90_500L, parseTrimTime("1:30.5"))
        assertNull(parseTrimTime("abc"))
        assertNull(parseTrimTime("1:2:3:4"))
        assertNull(parseTrimTime("1.5:30"))
        assertNull(parseTrimTime(""))
    }

    @Test
    fun formatsTimes() {
        assertEquals("1:30", formatTrimTime(90_000))
        assertEquals("1:02:03", formatTrimTime(3_723_000))
    }

    @Test
    fun checksTheRange() {
        assertEquals(TrimInput.None, checkTrimInput("", ""))
        assertEquals(TrimInput.Range(10_000, 0), checkTrimInput("10", ""))
        assertEquals(TrimInput.Range(0, 20_000), checkTrimInput("", "0:20"))
        assertEquals(TrimInput.Range(10_000, 20_000), checkTrimInput("10", "20"))
        assertEquals(TrimInput.Invalid, checkTrimInput("20", "10"))
        assertEquals(TrimInput.Invalid, checkTrimInput("x", ""))
    }
}
