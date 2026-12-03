package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchTest {

    @Test
    fun arabicNormalization() {
        assertEquals("اخبار اليوم", normalizeSearchText("أَخْبَارُ  اليَوْم"))
        assertEquals("مدرسة", normalizeSearchText("مــدرســة")) // tatweel dropped
        assertTrue(textMatches("اخبار", "أخبار عاجلة", "https://news.example.com"))
        assertTrue(textMatches("احمد", "أحمد", ""))
    }

    @Test
    fun latinCaseAndAccentsFoldByCaseOnly() {
        assertTrue(textMatches("NEWS", "Breaking news today", ""))
        assertFalse(textMatches("sports", "Breaking news today", ""))
    }

    @Test
    fun everyQueryWordMustMatchSomewhere() {
        assertTrue(textMatches("red car", "The red one", "https://x/car"))
        assertFalse(textMatches("red boat", "The red one", "https://x/car"))
        assertTrue(textMatches("", "anything", ""))
        assertTrue(textMatches("   ", "anything", ""))
    }

    @Test
    fun urlIsSearchable() {
        assertTrue(textMatches("example", "A title", "https://sub.example.com/page"))
    }
}
