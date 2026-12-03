package com.deeper.download.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshLogicTest {
    // A fixed "now": 2026-12-03T12:00:00Z. All times are epoch milliseconds.
    private val now = 1_796_299_200_000L
    private val hour = 3_600_000L

    @Test
    fun expiredStatusesRefresh() {
        assertTrue(shouldRefreshLink(403, null, now))
        assertTrue(shouldRefreshLink(410, null, now))
    }

    @Test
    fun expiredStatusRefreshesEvenWithFutureExpiry() {
        // The server has already refused the link; a later nominal expiry changes nothing.
        assertTrue(shouldRefreshLink(403, now + hour, now))
        assertTrue(shouldRefreshLink(410, now + 24 * hour, now))
    }

    @Test
    fun successAndRedirectStatusesDoNotRefresh() {
        for (status in listOf(200, 201, 204, 206, 301, 302, 304, 307, 308)) {
            assertFalse("status $status", shouldRefreshLink(status, null, now))
        }
    }

    @Test
    fun otherErrorStatusesDoNotRefresh() {
        // Auth, bad request, throttling and server errors are not an expired link.
        // 404 is here on purpose: the spec offers Refresh for exactly 403 and 410.
        for (status in listOf(400, 401, 404, 405, 408, 429, 500, 502, 503)) {
            assertFalse("status $status", shouldRefreshLink(status, null, now))
        }
    }

    @Test
    fun unknownValuesDoNotRefresh() {
        assertFalse(shouldRefreshLink(null, null, now))
        assertFalse(shouldRefreshLink(0, null, now))
        assertFalse(shouldRefreshLink(-1, null, now))
        assertFalse(shouldRefreshLink(999, null, now))
    }

    @Test
    fun passedExpiryRefreshes() {
        assertTrue(shouldRefreshLink(null, now - hour, now))
        assertTrue(shouldRefreshLink(null, now - 1, now))
        // Reached exactly now counts as expired.
        assertTrue(shouldRefreshLink(null, now, now))
    }

    @Test
    fun futureExpiryDoesNotRefresh() {
        assertFalse(shouldRefreshLink(null, now + 1, now))
        assertFalse(shouldRefreshLink(null, now + hour, now))
        assertFalse(shouldRefreshLink(200, now + hour, now))
    }

    @Test
    fun passedExpiryRefreshesEvenAfterASuccessStatus() {
        // Either signal is enough: the link's known lifetime is over.
        assertTrue(shouldRefreshLink(200, now - hour, now))
        assertTrue(shouldRefreshLink(302, now, now))
    }
}
