package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetValidatorTest {

    private val hex = "0123456789abcdef0123456789abcdef01234567"
    // The same 20 bytes as `hex`, base32-encoded (RFC 4648).
    private val base32 = "AERUKZ4JVPG66AJDIVTYTK6N54ASGRLH"

    @Test
    fun validHexMagnets() {
        assertTrue(isValidMagnetLink("magnet:?xt=urn:btih:$hex"))
        assertTrue(isValidMagnetLink("magnet:?xt=urn:btih:$hex&dn=Name&tr=udp%3A%2F%2Ftracker"))
        assertTrue(isValidMagnetLink("MAGNET:?XT=URN:BTIH:${hex.uppercase()}"))
        assertTrue(isValidMagnetLink("  magnet:?xt=urn:btih:$hex  "))
        assertEquals(hex, magnetInfoHash("magnet:?xt=urn:btih:${hex.uppercase()}")) // normalized to lowercase
        assertEquals(hex, magnetInfoHash("magnet:?dn=X&xt=urn:btih:$hex"))           // xt need not be first
    }

    @Test
    fun validBase32MagnetsDecodeToTheSameHash() {
        assertTrue(isValidMagnetLink("magnet:?xt=urn:btih:$base32"))
        assertEquals(hex, magnetInfoHash("magnet:?xt=urn:btih:$base32"))
        assertEquals(hex, magnetInfoHash("magnet:?xt=urn:btih:${base32.lowercase()}"))
    }

    @Test
    fun invalidMagnets() {
        assertFalse(isValidMagnetLink("magnet:?xt=urn:btih:0123"))                        // too short
        assertFalse(isValidMagnetLink("magnet:?xt=urn:btih:${hex}ff"))                    // too long
        assertFalse(isValidMagnetLink("magnet:?xt=urn:btih:${"g".repeat(40)}"))           // not hex
        assertFalse(isValidMagnetLink("magnet:?xt=urn:btih:${"0".repeat(32)}"))           // '0' is not base32
        assertFalse(isValidMagnetLink("magnet:?xt=urn:sha1:$hex"))                        // wrong urn kind
        assertFalse(isValidMagnetLink("magnet:?dn=NoHashHere"))                           // no xt at all
        assertFalse(isValidMagnetLink("magnet:xt=urn:btih:$hex"))                         // missing '?'
        assertFalse(isValidMagnetLink("https://example.com/file.torrent"))                // not a magnet
        assertFalse(isValidMagnetLink(""))
        assertNull(magnetInfoHash("magnet:?xt=urn:btih:xyz"))
    }

    @Test
    fun looksLikeIsOnlyAboutIntent() {
        assertTrue(looksLikeMagnetLink("magnet:?xt=urn:btih:broken"))
        assertTrue(looksLikeMagnetLink("  Magnet:?dn=x"))
        assertFalse(looksLikeMagnetLink("https://example.com"))
        assertFalse(looksLikeMagnetLink("magnetron"))
    }
}
