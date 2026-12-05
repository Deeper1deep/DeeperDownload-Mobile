package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BubbleProgressTest {
    @Test
    fun noActiveDownloadsHidesTheBubble() {
        assertNull(bubbleState(emptyList()))
        assertNull(bubbleState(listOf(BubbleItem(active = false, totalBytes = 100, downloadedBytes = 50))))
    }

    @Test
    fun percentIsOverallOverSizedDownloads() {
        val state = bubbleState(
            listOf(
                BubbleItem(true, 100, 50),
                BubbleItem(true, 300, 150),
                BubbleItem(true, -1, 0),
                BubbleItem(false, 1000, 1000),
            ),
        )!!
        assertEquals(3, state.count)
        assertEquals(50, state.percent)
    }

    @Test
    fun unknownSizesGiveNoPercent() {
        val state = bubbleState(listOf(BubbleItem(true, -1, 10)))!!
        assertEquals(1, state.count)
        assertNull(state.percent)
    }
}
