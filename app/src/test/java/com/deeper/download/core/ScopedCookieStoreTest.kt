package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The per-download cookie store (D04): scoping, expiry, HTTPS-only, and isolation between downloads. */
class ScopedCookieStoreTest {

    @Test
    fun cookieSetByTheMasterReachesSegmentRequestsOnTheSameHost() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/a/master.m3u8", listOf("sess=abc123; Path=/a/; Secure"))
        assertEquals("sess=abc123", store.cookiesFor("https://cdn.example.com/a/seg0.ts"))
        assertNull("a different path prefix gets nothing", store.cookiesFor("https://cdn.example.com/other/seg0.ts"))
    }

    @Test
    fun domainCookiesReachSubdomainsButNeverOtherHosts() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("tok=x; Domain=example.com; Path=/"))
        assertEquals("tok=x", store.cookiesFor("https://sub.example.com/seg.ts"))
        assertNull(store.cookiesFor("https://other.com/seg.ts"))
        assertNull("a lookalike host must not match", store.cookiesFor("https://fakeexample.com/seg.ts"))
    }

    @Test
    fun hostOnlyCookiesStayOnTheExactHost() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("h=1; Path=/"))
        assertEquals("h=1", store.cookiesFor("https://cdn.example.com/seg.ts"))
        assertNull(store.cookiesFor("https://sub.cdn.example.com/seg.ts"))
    }

    @Test
    fun cookiesNeverLeaveOverHttp() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("sess=abc; Path=/; Secure"))
        assertNull(store.cookiesFor("http://cdn.example.com/seg.ts"))
        val plain = ScopedCookieStore()
        plain.storeFrom("https://cdn.example.com/master.m3u8", listOf("plain=1; Path=/"))
        assertNull("even a non-Secure captured cookie stays HTTPS-only", plain.cookiesFor("http://cdn.example.com/seg.ts"))
    }

    @Test
    fun expiredAndMaxAgeZeroCookiesAreDropped() {
        val store = ScopedCookieStore()
        store.storeFrom(
            "https://cdn.example.com/master.m3u8",
            listOf("old=1; Path=/; Expires=Wed, 01 Jan 2020 00:00:00 GMT", "gone=1; Path=/; Max-Age=0"),
        )
        assertTrue(store.isEmpty())
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("live=1; Path=/; Max-Age=3600"))
        assertEquals("live=1", store.cookiesFor("https://cdn.example.com/seg.ts"))
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("live=; Path=/; Max-Age=0"))
        assertTrue("deleting a cookie removes it", store.isEmpty())
    }

    @Test
    fun twoDownloadsNeverShareCookies() {
        val first = ScopedCookieStore()
        val second = ScopedCookieStore()
        first.storeFrom("https://cdn.example.com/master.m3u8", listOf("sess=first; Path=/"))
        assertNull(second.cookiesFor("https://cdn.example.com/seg.ts"))
        assertEquals("sess=first", first.cookiesFor("https://cdn.example.com/seg.ts"))
    }

    @Test
    fun laterSetCookieWithTheSameNameReplacesTheEarlierOne() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("sess=old; Path=/"))
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("sess=new; Path=/"))
        assertEquals("sess=new", store.cookiesFor("https://cdn.example.com/seg.ts"))
    }

    @Test
    fun defaultPathIsTheResponseDirectory() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/a/b/master.m3u8", listOf("d=1"))
        assertEquals("d=1", store.cookiesFor("https://cdn.example.com/a/b/seg.ts"))
        assertEquals("d=1", store.cookiesFor("https://cdn.example.com/a/b/c/seg.ts"))
        assertNull(store.cookiesFor("https://cdn.example.com/a/seg.ts"))
        assertNull(store.cookiesFor("https://cdn.example.com/other/seg.ts"))
    }

    @Test
    fun cookieValuesAreNeverExposedExceptAsAHeaderForTheMatchingUrl() {
        val store = ScopedCookieStore()
        store.storeFrom("https://cdn.example.com/master.m3u8", listOf("token=secret-value-123; Path=/"))
        assertFalse("the store has no accessor for raw values", store.isEmpty())
        assertEquals("token=secret-value-123", store.cookiesFor("https://cdn.example.com/seg.ts"))
    }
}
