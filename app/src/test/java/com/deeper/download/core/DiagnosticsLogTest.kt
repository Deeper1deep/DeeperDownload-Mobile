package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsLogTest {

    @Test
    fun capacityDropsOldest() {
        val buffer = DiagnosticsBuffer(capacity = 3)
        for (i in 1..5) buffer.add(i.toLong(), "t", "event $i")
        assertEquals(3, buffer.size)
        assertEquals(listOf("event 3", "event 4", "event 5"), buffer.entries().map { it.message })
    }

    @Test
    fun defaultCapacityIs200() {
        val buffer = DiagnosticsBuffer()
        for (i in 1..250) buffer.add(i.toLong(), "t", "e$i")
        assertEquals(200, buffer.size)
        assertEquals("e51", buffer.entries().first().message)
        assertEquals("e250", buffer.entries().last().message)
    }

    @Test
    fun orderingAndClear() {
        val buffer = DiagnosticsBuffer()
        buffer.add(30, "c", "third")
        buffer.add(10, "a", "first")
        // Insertion order is kept (the buffer does not sort by clock).
        assertEquals(listOf("third", "first"), buffer.entries().map { it.message })
        buffer.clear()
        assertEquals(0, buffer.size)
    }

    @Test
    fun longMessagesAreTruncated() {
        val buffer = DiagnosticsBuffer()
        buffer.add(1, "t", "the download failed again and ".repeat(40)) // long prose, not a token
        val stored = buffer.entries().single().message
        assertEquals(DIAGNOSTIC_MESSAGE_MAX, stored.length)
        assertTrue(stored.endsWith("…"))
        assertEquals("short", truncateDiagnosticMessage("short"))
    }

    @Test
    fun redactsUrlQueriesAndFragments() {
        val out = redactDiagnosticText("GET https://cdn.example.com/v.mp4?token=abc123&x=1 failed; see https://a.b/p#frag")
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("frag"))
        assertTrue(out.contains("https://cdn.example.com/v.mp4…"))
        assertTrue(out.contains("https://a.b/p…"))
        // A URL without a query is left alone.
        assertEquals("at https://a.b/plain", redactDiagnosticText("at https://a.b/plain"))
    }

    @Test
    fun redactsSecretsAndTokens() {
        assertTrue(redactDiagnosticText("token=supersecretvalue").contains("<redacted>"))
        assertFalse(redactDiagnosticText("token=supersecretvalue").contains("supersecretvalue"))
        assertTrue(redactDiagnosticText("Authorization: Bearer abcdefghij.klmnop").contains("Bearer <redacted>"))
        assertTrue(redactDiagnosticText("password: hunter2hunter").contains("<redacted>"))
        // A long hex/base64 run is treated as a token.
        val hashed = redactDiagnosticText("id 0123456789abcdef0123456789abcdef01234567 end")
        assertFalse(hashed.contains("0123456789abcdef0123456789abcdef01234567"))
        // Ordinary prose survives.
        assertEquals("download failed with HTTP 403", redactDiagnosticText("download failed with HTTP 403"))
    }

    @Test
    fun storedLinesRoundTrip() {
        val buffer = DiagnosticsBuffer()
        buffer.add(111, "engine", "failed https://x.y/f?sig=zzz")
        buffer.add(222, "crash", "boom | pipe\nnewline")
        val lines = buffer.entries().map { it.toStoredLine() }
        val restored = DiagnosticsBuffer.restore(lines)
        assertEquals(2, restored.size)
        assertEquals(111L, restored.entries()[0].atMs)
        assertEquals("engine", restored.entries()[0].tag)
        assertFalse(restored.entries()[0].message.contains("zzz"))
        assertFalse(restored.entries()[1].message.contains("\n"))
        // Bad lines are skipped, not fatal.
        assertEquals(0, DiagnosticsBuffer.restore(listOf("garbage", "1|only")).size)
    }

    @Test
    fun formatRendersOldestFirst() {
        val buffer = DiagnosticsBuffer()
        buffer.add(1, "a", "one")
        buffer.add(2, "b", "two")
        assertEquals("T1 a one\nT2 b two", buffer.format { "T$it" })
    }
}
