package com.deeper.download.platform

import com.deeper.download.engine.hostOfUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/** Pure engine helpers (D23/D24/D26): no Android runtime, no network. */
class DownloadEngineHelpersTest {

    @Test
    fun sameMediaKeyIgnoresTheQueryButNotHostOrPath() {
        assertTrue(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8?token=old",
            "https://cdn.example.com/a/master.m3u8?token=new",
        ))
        assertFalse(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8?token=1",
            "https://cdn.example.com/b/master.m3u8?token=1",
        ))
        assertFalse(sameMediaKey(
            "https://cdn.example.com/a/master.m3u8",
            "https://other.example.com/a/master.m3u8",
        ))
        assertFalse(sameMediaKey("not a url", "https://cdn.example.com/a/master.m3u8"))
        assertFalse(sameMediaKey("https://cdn.example.com/a/master.m3u8", "not a url"))
    }

    /** A stand-in for `android.system.ErrnoException`: the helper reads it by name and errno field, never by import. */
    private class ErrnoException(val errno: Int) : IOException("write failed")

    @Test
    fun fullDiskIsDetectedByErrnoKindBeforeMessageText() {
        assertTrue(isNoSpaceError(IOException("write failed", ErrnoException(28))))
        assertTrue(isNoSpaceError(IOException("write failed", ErrnoException(122))))
        assertFalse(isNoSpaceError(IOException("write failed", ErrnoException(13))))
        assertTrue("the message fallback is kept for filesystems with no errno", isNoSpaceError(IOException("ENOSPC")))
        assertTrue(isNoSpaceError(IOException("No space left on device")))
        assertFalse(isNoSpaceError(IOException("Connection reset")))
    }

    @Test
    fun tlsDnsAndTimeoutAreDistinguishedFromGenericNetworkErrors() {
        assertEquals("tls", tlsDnsTimeoutCode(SSLHandshakeException("bad cert")))
        assertEquals("dns", tlsDnsTimeoutCode(UnknownHostException("cdn.example.com")))
        assertEquals("timeout", tlsDnsTimeoutCode(SocketTimeoutException("read timed out")))
        assertEquals("tls", tlsDnsTimeoutCode(IOException("wrapped", SSLHandshakeException("bad cert"))))
        assertNull(tlsDnsTimeoutCode(IOException("Connection reset")))
    }

    @Test
    fun hostOfUrlKeepsOnlyTheHost() {
        assertEquals(
            "cdn.example.com",
            hostOfUrl("https://cdn.example.com/a/master.m3u8?token=secret-value&sig=abc#frag"),
        )
        assertNull(hostOfUrl("not a url"))
        assertNull(hostOfUrl(null))
    }
}
