package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebEngineStatusTest {
    @Test fun readsChromiumMajorFromUserAgent() {
        val ua = "Mozilla/5.0 (Linux; Android 16; SM-A356B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.7258.158 Mobile Safari/537.36"
        assertEquals(139, chromiumMajorOf(ua))
    }

    @Test fun unknownWhenNoChromeToken() {
        assertNull(chromiumMajorOf("SomethingElse/1.0"))
        assertNull(chromiumMajorOf(null))
        assertNull(chromiumMajorOf(""))
    }

    @Test fun classifiesStatus() {
        assertEquals(WebEngineStatus.UNAVAILABLE, classifyWebEngine(false, emptyList()))
        assertEquals(WebEngineStatus.UNAVAILABLE, classifyWebEngine(false, listOf("MULTI_PROFILE")))
        assertEquals(WebEngineStatus.LIMITED, classifyWebEngine(true, listOf("MULTI_PROFILE")))
        assertEquals(WebEngineStatus.FULL, classifyWebEngine(true, emptyList()))
    }
}
