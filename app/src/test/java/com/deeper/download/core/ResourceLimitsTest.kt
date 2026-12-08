package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceLimitsTest {

    @Test
    fun unlimitedDownloadsAreCappedAndSettingsBelowTheCapAreKept() {
        assertEquals(8, ResourceLimits.maxDownloads(0, lowMemory = false))
        assertEquals(3, ResourceLimits.maxDownloads(3, lowMemory = false))
        assertEquals(5, ResourceLimits.maxDownloads(5, lowMemory = false))
        assertEquals(8, ResourceLimits.maxDownloads(50, lowMemory = false))
    }

    @Test
    fun lowMemoryDevicesRunFewerDownloads() {
        assertEquals(3, ResourceLimits.maxDownloads(0, lowMemory = true))
        assertEquals(3, ResourceLimits.maxDownloads(5, lowMemory = true))
        assertEquals(2, ResourceLimits.maxDownloads(2, lowMemory = true))
    }

    @Test
    fun oneDownloadKeepsItsConnectionSetting() {
        assertEquals(16, ResourceLimits.connectionsFor(16, 1, lowMemory = false))
        assertEquals(32, ResourceLimits.connectionsFor(32, 1, lowMemory = false))
    }

    @Test
    fun manyDownloadsShareTheConnectionBudget() {
        assertEquals(21, ResourceLimits.connectionsFor(32, 3, lowMemory = false))
        assertEquals(8, ResourceLimits.connectionsFor(32, 8, lowMemory = false))
        val total = (1..8).sumOf { ResourceLimits.connectionsFor(32, 8, lowMemory = false) }
        assertTrue(total <= ResourceLimits.connectionBudget(false))
    }

    @Test
    fun lowMemoryDevicesUseFewerConnectionsPerFileAndInTotal() {
        assertEquals(8, ResourceLimits.connectionsFor(32, 1, lowMemory = true))
        assertEquals(8, ResourceLimits.connectionsFor(16, 2, lowMemory = true))
        assertEquals(1, ResourceLimits.connectionsFor(16, 100, lowMemory = true))
    }

    @Test
    fun theConnectionCountIsAlwaysAtLeastOne() {
        assertEquals(1, ResourceLimits.connectionsFor(0, 0, lowMemory = false))
        assertEquals(1, ResourceLimits.connectionsFor(-4, 5, lowMemory = true))
    }

    @Test
    fun theThreadPoolCoversEveryAllowedConnection() {
        assertTrue(ResourceLimits.ioThreads(false) > ResourceLimits.connectionBudget(false))
        assertTrue(ResourceLimits.ioThreads(true) > ResourceLimits.connectionBudget(true))
        assertTrue(ResourceLimits.ioThreads(true) < ResourceLimits.ioThreads(false))
    }

    @Test
    fun lowMemoryIsDecidedByTheHeapLimit() {
        assertTrue(ResourceLimits.isLowMemory(128L * 1024 * 1024))
        assertTrue(ResourceLimits.isLowMemory(192L * 1024 * 1024))
        assertFalse(ResourceLimits.isLowMemory(256L * 1024 * 1024))
    }
}
