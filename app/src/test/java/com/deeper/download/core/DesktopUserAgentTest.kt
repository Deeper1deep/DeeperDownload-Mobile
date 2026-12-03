package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopUserAgentTest {

    private val mobile =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    @Test
    fun transformsTheAppUserAgent() {
        val desktop = desktopUserAgent(mobile)
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36",
            desktop,
        )
        assertFalse(desktop.contains("Mobile"))
        assertFalse(desktop.contains("Android"))
        assertTrue(desktop.contains("Chrome/124.0")) // the browser version survives
    }

    @Test
    fun transformsADeviceUserAgent() {
        val pixel = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
        val desktop = desktopUserAgent(pixel)
        assertTrue(desktop.startsWith("Mozilla/5.0 (X11; Linux x86_64)"))
        assertTrue(desktop.contains("Chrome/130.0.0.0"))
        assertFalse(desktop.contains("Pixel"))
    }

    @Test
    fun fallsBackForMissingOrUnknownAgents() {
        assertEquals(FALLBACK_DESKTOP_USER_AGENT, desktopUserAgent(null))
        assertEquals(FALLBACK_DESKTOP_USER_AGENT, desktopUserAgent(""))
        assertEquals(FALLBACK_DESKTOP_USER_AGENT, desktopUserAgent("SomeOtherBrowser/1.0"))
    }
}
