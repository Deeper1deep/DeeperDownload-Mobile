package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramCaptionTest {
    private val ig = "https://www.instagram.com/reel/ABC123/"

    private fun name(caption: String?) = instagramCaptionName(ig, caption)?.let { titleFileName(it, "ABC123", "mp4") }

    @Test fun normalCaption() = assertEquals("Sunset at the beach.mp4", name("Sunset at the beach"))

    @Test fun invalidCharactersAreRemoved() = assertEquals("What is this.mp4", name("What / is: this?"))

    @Test fun whitespaceTrimmedAndCollapsed() = assertEquals("Hello world.mp4", name("  Hello \n  world  "))

    @Test fun longCaptionIsCut() {
        val n = name("a".repeat(500))!!
        assertEquals(true, n.length <= 104)
        assertEquals(true, n.endsWith(".mp4"))
    }

    @Test fun existingVideoExtensionIsNotDoubled() = assertEquals("clip.mp4", name("clip.mp4"))

    @Test fun dotInsideCaptionKeepsWholeText() = assertEquals("Great day Enjoy.mp4", name("Great day.Enjoy"))

    @Test fun emptyOrMissingCaptionFallsBack() {
        assertNull(instagramCaptionName(ig, null))
        assertNull(instagramCaptionName(ig, "   "))
        assertNull(instagramCaptionName(ig, "///???"))
    }

    @Test fun otherSitesAreUntouched() {
        assertNull(instagramCaptionName("https://www.tiktok.com/@a/video/1", "caption"))
        assertNull(instagramCaptionName("https://www.youtube.com/watch?v=1", "caption"))
    }
}
