package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickLinksTest {

    @Test
    fun theFourLaunchTiles() {
        assertEquals(4, QUICK_LINKS.size)
        assertEquals(
            listOf("YouTube", "TikTok", "Instagram", "Facebook"),
            QUICK_LINKS.map { it.name },
        )
        assertEquals(
            listOf(
                "https://m.youtube.com",
                "https://www.tiktok.com",
                "https://www.instagram.com",
                "https://m.facebook.com",
            ),
            QUICK_LINKS.map { it.url },
        )
    }

    @Test
    fun namesAndUrlsAreValid() {
        for (link in QUICK_LINKS) {
            assertTrue(link.id.isNotBlank())
            assertTrue(link.name.isNotBlank())
            assertTrue(link.url.startsWith("https://"))
            // The host really belongs to the brand on the tile.
            assertTrue(link.url.contains(link.id, ignoreCase = true))
        }
        assertEquals(QUICK_LINKS.size, QUICK_LINKS.map { it.id }.toSet().size)
        assertEquals(QuickLinkBrand.entries.toSet(), QUICK_LINKS.map { it.brand }.toSet())
    }
}
