package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatLogicTest {
    @Test
    fun bytesBelowOneKbHaveNoDecimal() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("1 B", formatBytes(1))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1023 B", formatBytes(1023))
    }

    @Test
    fun bytesUseOneDecimalAnd1024Steps() {
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("1.0 MB", formatBytes(1024 * 1024))
        assertEquals("1.5 MB", formatBytes(1536 * 1024))
        assertEquals("1.0 GB", formatBytes(1024L * 1024 * 1024))
        assertEquals("2.5 GB", formatBytes(2684354560L))
    }

    @Test
    fun bytesStayInGbBeyondOneTb() {
        // GB is the largest unit these helpers use.
        assertEquals("1024.0 GB", formatBytes(1024L * 1024 * 1024 * 1024))
    }

    @Test
    fun negativeBytesAreTreatedAsZero() {
        assertEquals("0 B", formatBytes(-1))
        assertEquals("0 B", formatBytes(-5000))
    }

    @Test
    fun speedsAreBytesPerSecond() {
        assertEquals("0 B/s", formatSpeed(0))
        assertEquals("512 B/s", formatSpeed(512))
        assertEquals("1.5 KB/s", formatSpeed(1536))
        assertEquals("1.5 MB/s", formatSpeed(1572864))
        assertEquals("0 B/s", formatSpeed(-100))
    }

    @Test
    fun etaIsUnknownWithoutSpeed() {
        assertEquals("--", formatEta(1000, 0))
        assertEquals("--", formatEta(1000, -5))
        assertEquals("--", formatEta(0, 0))
    }

    @Test
    fun etaFormats() {
        assertEquals("0s", formatEta(0, 100))
        assertEquals("45s", formatEta(4500, 100))
        assertEquals("59s", formatEta(5900, 100))
        assertEquals("1m 0s", formatEta(6000, 100))
        assertEquals("3m 20s", formatEta(20000, 100))
        assertEquals("1h 0m", formatEta(360000, 100))
        assertEquals("1h 5m", formatEta(390000, 100))
        assertEquals("2h 30m", formatEta(900000, 100))
    }

    @Test
    fun etaRoundsUpAPartSecond() {
        assertEquals("11s", formatEta(1001, 100))
        assertEquals("1s", formatEta(1, 1000))
    }

    @Test
    fun etaTreatsNegativeRemainingAsDone() {
        assertEquals("0s", formatEta(-100, 100))
    }
}
