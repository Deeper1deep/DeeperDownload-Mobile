package com.deeper.download.core

import com.deeper.download.core.RequestSecurity.RedirectVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestSecurityTest {

    @Test
    fun onlyHttpsMayCarryCookiesAndCredentials() {
        assertTrue(RequestSecurity.mayCarryCredentials("https://example.com/a"))
        assertTrue(RequestSecurity.mayCarryCredentials("HTTPS://example.com/a"))
        assertFalse(RequestSecurity.mayCarryCredentials("http://example.com/a"))
        assertFalse(RequestSecurity.mayCarryCredentials("ftp://example.com/a"))
        assertFalse(RequestSecurity.mayCarryCredentials("not a url"))
    }

    @Test
    fun hostComparisonIgnoresCaseAndPathButNotTheHost() {
        assertTrue(RequestSecurity.sameHost("https://Example.com/a", "https://example.com:8443/b"))
        assertFalse(RequestSecurity.sameHost("https://example.com/a", "https://cdn.example.com/a"))
        assertFalse(RequestSecurity.sameHost("https://example.com/a", "https://example.org/a"))
        assertFalse(RequestSecurity.sameHost("garbage", "garbage"))
        assertEquals("example.com", RequestSecurity.hostOf("https://example.com/x"))
        assertNull(RequestSecurity.hostOf("mailto:a@b.c"))
    }

    @Test
    fun httpToHttpsAndSameSchemeRedirectsAreAllowed() {
        assertEquals(RedirectVerdict.ALLOW, RequestSecurity.checkRedirect("http://a.com/x", "https://a.com/x"))
        assertEquals(RedirectVerdict.ALLOW, RequestSecurity.checkRedirect("https://a.com/x", "https://cdn.b.com/y"))
        assertEquals(RedirectVerdict.ALLOW, RequestSecurity.checkRedirect("http://a.com/x", "http://b.com/y"))
    }

    @Test
    fun httpsToHttpIsADowngrade() {
        assertEquals(RedirectVerdict.DOWNGRADE, RequestSecurity.checkRedirect("https://a.com/x", "http://a.com/x"))
    }

    @Test
    fun nonWebSchemesAreRefused() {
        for (to in listOf("ftp://a.com/f", "file:///sdcard/x", "intent://x#Intent;end", "javascript:alert(1)", "content://x/y")) {
            assertEquals(to, RedirectVerdict.UNSUPPORTED_SCHEME, RequestSecurity.checkRedirect("https://a.com/x", to))
        }
    }

    @Test
    fun aPublicHostCannotRedirectToTheLocalNetwork() {
        for (to in listOf(
            "http://localhost/admin", "http://127.0.0.1:8080/", "http://10.0.0.1/", "http://192.168.1.1/",
            "http://172.16.0.5/", "http://169.254.169.254/latest", "http://[::1]/", "http://[fd00::1]/",
            "http://[fe80::1]/", "http://[::ffff:127.0.0.1]/", "http://printer.localhost/",
        )) {
            assertEquals(to, RedirectVerdict.LOCAL_TARGET, RequestSecurity.checkRedirect("http://a.com/x", to))
        }
    }

    @Test
    fun aLocalHostMayRedirectWithinTheLocalNetwork() {
        assertEquals(RedirectVerdict.ALLOW, RequestSecurity.checkRedirect("http://192.168.1.10/a", "http://192.168.1.11/b"))
        assertEquals(RedirectVerdict.ALLOW, RequestSecurity.checkRedirect("http://localhost:8080/a", "http://127.0.0.1:8081/b"))
    }

    @Test
    fun publicAddressesAreNotTreatedAsLocal() {
        for (h in listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "11.0.0.1", "192.169.0.1", "example.com", "100.63.0.1", "2001:4860::8888")) {
            assertFalse(h, RequestSecurity.isLocalHost(h))
        }
        assertTrue(RequestSecurity.isLocalHost("100.64.0.1"))
        assertTrue(RequestSecurity.isLocalHost("0.0.0.0"))
    }

    @Test
    fun credentialHeaderListCoversTheSensitiveOnes() {
        val names = RequestSecurity.CREDENTIAL_HEADERS.map { it.lowercase() }
        assertTrue("cookie" in names && "authorization" in names && "proxy-authorization" in names)
    }
}
