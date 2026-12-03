package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FresherMediaTest {
    private val stale = "https://cdn.example.com/v/42/master.m3u8?token=OLD&exp=1"

    @Test
    fun picksTheNewlySignedAddressOfTheSameMedia() {
        val fresh = "https://cdn.example.com/v/42/master.m3u8?token=NEW&exp=2"
        assertEquals(fresh, findFresherUrl(stale, listOf("https://cdn.example.com/v/7/master.m3u8?token=X", fresh)))
    }

    @Test
    fun lastMatchWins() {
        val a = "https://cdn.example.com/v/42/master.m3u8?token=A"
        val b = "https://cdn.example.com/v/42/master.m3u8?token=B"
        assertEquals(b, findFresherUrl(stale, listOf(a, b)))
    }

    @Test
    fun hostCaseAndFragmentDoNotMatter() {
        val fresh = "https://CDN.Example.com/v/42/master.m3u8?token=NEW#t=1"
        assertEquals(fresh, findFresherUrl(stale, listOf(fresh)))
    }

    @Test
    fun staleStillOfferedMeansNothingFresher() {
        assertNull(findFresherUrl(stale, listOf(stale, "https://cdn.example.com/v/42/master.m3u8?token=NEW")))
    }

    @Test
    fun differentVideoWithTheSameFileNameIsNotAMatch() {
        assertNull(findFresherUrl(stale, listOf("https://cdn.example.com/v/43/master.m3u8?token=NEW")))
        assertNull(findFresherUrl(stale, listOf("https://other.example.com/v/42/master.m3u8?token=NEW")))
    }

    @Test
    fun nonHttpAndEmptyInputs() {
        assertNull(findFresherUrl(stale, emptyList()))
        assertNull(findFresherUrl("blob:abc", listOf("blob:abc2")))
        assertNull(findFresherUrl("not a url", listOf("not a url?x")))
    }
}
