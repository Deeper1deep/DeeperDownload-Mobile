package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureMessagesTest {

    @Test
    fun mapsTheNamedFailures() {
        assertEquals(FailureMessage.NO_NETWORK, failureInfoFor("network").message)
        assertEquals(FailureMessage.STORAGE_FULL, failureInfoFor("storage").message)
        assertEquals(FailureMessage.STREAM_ERROR, failureInfoFor("stream").message)
        assertEquals(FailureMessage.REDIRECT_BLOCKED, failureInfoFor("redirect").message)
        assertEquals(FailureMessage.UNKNOWN, failureInfoFor(null).message)
        assertEquals(FailureMessage.UNKNOWN, failureInfoFor("incomplete").message)
        assertEquals(FailureMessage.UNKNOWN, failureInfoFor("something-else").message)
    }

    @Test
    fun httpCodes() {
        assertEquals(FailureInfo(FailureMessage.SIGN_IN_REQUIRED, 401), failureInfoFor("http:401"))
        assertEquals(FailureInfo(FailureMessage.HTTP_REFUSED, 403), failureInfoFor("http:403"))
        assertEquals(FailureInfo(FailureMessage.LINK_EXPIRED, 410), failureInfoFor("http:410"))
        assertEquals(FailureInfo(FailureMessage.NOT_FOUND, 404), failureInfoFor("http:404"))
        assertEquals(FailureInfo(FailureMessage.SERVER_ERROR, 500), failureInfoFor("http:500"))
        assertEquals(FailureInfo(FailureMessage.SERVER_ERROR, 503), failureInfoFor("http:503"))
        assertEquals(FailureInfo(FailureMessage.RATE_LIMITED, 429), failureInfoFor("http:429"))
        assertEquals(FailureInfo(FailureMessage.HTTP_ERROR, 400), failureInfoFor("http:400"))
        assertEquals(FailureInfo(FailureMessage.HTTP_ERROR, 0), failureInfoFor("http:abc"))
    }

    @Test
    fun transportFailuresHaveTheirOwnCodes() {
        assertEquals(FailureMessage.TLS_ERROR, failureInfoFor("tls").message)
        assertEquals(FailureMessage.DNS_ERROR, failureInfoFor("dns").message)
        assertEquals(FailureMessage.TIMEOUT_ERROR, failureInfoFor("timeout").message)
    }

    @Test
    fun thirdPartyCookiesBlockedIsRecordedOnlyFor401And403() {
        // D18: the flag reaches the failure info only when the setting was on and the server
        // refused the request; other codes and an off setting never carry it.
        assertTrue(failureInfoFor("http:403", thirdPartyCookiesBlocked = true).thirdPartyCookiesBlocked)
        assertTrue(failureInfoFor("http:401", thirdPartyCookiesBlocked = true).thirdPartyCookiesBlocked)
        assertFalse(failureInfoFor("http:404", thirdPartyCookiesBlocked = true).thirdPartyCookiesBlocked)
        assertFalse(failureInfoFor("http:403", thirdPartyCookiesBlocked = false).thirdPartyCookiesBlocked)
        assertFalse(failureInfoFor("timeout", thirdPartyCookiesBlocked = true).thirdPartyCookiesBlocked)
    }

    @Test
    fun mergeAndQualityGoneFailures() {
        assertEquals(FailureMessage.MERGE_FAILED, failureInfoFor("merge").message)
        assertEquals(FailureMessage.QUALITY_GONE, failureInfoFor("quality_gone").message)
    }

    @Test
    fun wifiOnlyWins() {
        assertEquals(FailureMessage.WIFI_ONLY_BLOCKED, failureInfoFor("network", wifiOnlyBlocked = true).message)
        assertEquals(FailureMessage.WIFI_ONLY_BLOCKED, failureInfoFor(null, wifiOnlyBlocked = true).message)
    }
}
