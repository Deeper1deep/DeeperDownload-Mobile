package com.deeper.download.ui

import com.deeper.download.core.CookieSource
import com.deeper.download.core.RequestContext
import com.deeper.download.engine.Analysis
import com.deeper.download.engine.Candidate
import com.deeper.download.engine.RequestContextInterceptor
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateIsolationTest {

    private val normalProfile = CookieSource { "session=normal-profile" }

    private fun cookieSent(incognito: Boolean): String? {
        val tag = RequestContext(pageUrl = null, userAgent = null, incognito = incognito)
        val request = Request.Builder().url("https://example.com/file.zip").tag(RequestContext::class.java, tag).build()
        return RequestContextInterceptor.applyContext(request, null, normalProfile).header("Cookie")
    }

    @Test
    fun aPrivateRequestNeverCarriesTheNormalProfilesCookies() {
        assertNull(cookieSent(incognito = true))
        assertEquals("session=normal-profile", cookieSent(incognito = false))
    }

    @Test
    fun everyChoiceOfAPrivateLinkStaysPrivate() {
        val candidate = Candidate(
            url = "https://example.com/a.zip",
            fileName = "a.zip",
            mimeType = "application/zip",
            sizeBytes = 1,
            announcesRanges = false,
            validator = null,
        )
        val analysis = Analysis("https://example.com/a.zip", null, listOf(candidate, candidate.copy(fileName = "b.zip")), isPage = true)
        assertTrue(analysis.asPrivate().candidates.all { it.isPrivate })
    }
}
