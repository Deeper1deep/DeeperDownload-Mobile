package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    @Test
    fun bytes() {
        assertEquals("0 B", Format.bytes(0))
        assertEquals("1023 B", Format.bytes(1023))
        assertEquals("1.0 KB", Format.bytes(1024))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("1.0 MB", Format.bytes(1024L * 1024))
        assertEquals("1.2 GB", Format.bytes((1.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("100 MB", Format.bytes(100L * 1024 * 1024))
        assertEquals("?", Format.bytes(-1))
    }

    @Test
    fun speedAndEta() {
        assertEquals("2.0 MB/s", Format.speed(2L * 1024 * 1024))
        assertEquals("1:05", Format.eta(65))
        assertEquals("1:01:01", Format.eta(3661))
        assertEquals("--:--", Format.eta(-1))
        assertEquals(50L, Format.etaSeconds(done = 500, total = 1000, bytesPerSecond = 10))
        assertEquals(-1L, Format.etaSeconds(done = 500, total = -1, bytesPerSecond = 10))
        assertEquals(-1L, Format.etaSeconds(done = 500, total = 1000, bytesPerSecond = 0))
    }
}

class ChunkPlanTest {
    private fun assertCovers(total: Long, chunkSize: Long) {
        val count = ChunkPlan.chunkCount(total, chunkSize)
        var expectedStart = 0L
        for (i in 0 until count) {
            assertEquals(expectedStart, ChunkPlan.start(i, chunkSize))
            val end = ChunkPlan.end(i, chunkSize, total)
            assertTrue(end > expectedStart)
            expectedStart = end
        }
        assertEquals(total, expectedStart)
    }

    @Test
    fun chunksCoverTheWholeFileWithoutGaps() {
        listOf(1L, 1000L, 512L * 1024, 512L * 1024 + 1, 100L * 1024 * 1024, 7_000_000_001L).forEach { total ->
            listOf(1, 4, 16, 32).forEach { c -> assertCovers(total, ChunkPlan.chunkSize(total, c)) }
        }
    }

    @Test
    fun chunkSizeStaysInBounds() {
        assertEquals(ChunkPlan.MIN_CHUNK, ChunkPlan.chunkSize(100_000, 32))
        assertEquals(ChunkPlan.MAX_CHUNK, ChunkPlan.chunkSize(10L * 1024 * 1024 * 1024, 1))
        assertEquals(1, ChunkPlan.chunkCount(100_000, ChunkPlan.chunkSize(100_000, 16)))
    }

    @Test
    fun largeFilesGiveEveryConnectionSeveralPieces() {
        val total = 200L * 1024 * 1024
        val count = ChunkPlan.chunkCount(total, ChunkPlan.chunkSize(total, 32))
        assertTrue("got $count", count >= 32 * 3)
    }
}

class ContentRangeTest {
    @Test
    fun parsesKnownTotal() {
        assertEquals(ContentRange(100, 199, 1000), ContentRange.parse("bytes 100-199/1000"))
    }

    @Test
    fun parsesUnknownTotal() {
        assertNull(ContentRange.parse("bytes 0-0/*")?.total)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(ContentRange.parse("nonsense"))
        assertNull(ContentRange.parse(null))
    }

    @Test
    fun parsesUnsatisfiedTotal() {
        assertEquals(500L, ContentRange.parseUnsatisfiedTotal("bytes */500"))
    }
}

class RateLimiterTest {
    @Test
    fun spacesOutReservationsAtTheConfiguredRate() {
        var now = 0L
        val limiter = RateLimiter(1000) { now }
        assertEquals(0L, limiter.reserve(500))
        assertEquals(500L, limiter.reserve(500))
        assertEquals(1000L, limiter.reserve(500))
        now = 5_000_000_000L
        assertEquals(0L, limiter.reserve(500))
    }

    @Test
    fun zeroMeansUnlimitedAndCanChangeLive() {
        var now = 0L
        val limiter = RateLimiter(0) { now }
        assertEquals(0L, limiter.reserve(10_000_000))
        limiter.bytesPerSecond = 1000
        limiter.reserve(1000)
        assertEquals(1000L, limiter.reserve(1000))
    }
}

class SpeedMeterTest {
    @Test
    fun steadyTransferGivesSteadySpeed() {
        val meter = SpeedMeter()
        assertEquals(0L, meter.update(0, 0))
        assertEquals(1000L, meter.update(1000, 1000))
        assertEquals(1000L, meter.update(2000, 2000))
    }

    @Test
    fun ignoresSamplesThatAreTooClose() {
        val meter = SpeedMeter()
        meter.update(0, 0)
        meter.update(1000, 1000)
        assertEquals(1000L, meter.update(1500, 1050))
    }
}

class FileCategoryTest {
    @Test
    fun classifiesByContentTypeThenExtension() {
        assertEquals(FileCategory.VIDEO, FileCategories.of("a.mp4", null))
        assertEquals(FileCategory.AUDIO, FileCategories.of("x", "audio/mpeg"))
        assertEquals(FileCategory.APK, FileCategories.of("x.apk", null))
        assertEquals(FileCategory.ARCHIVE, FileCategories.of("x.zip", null))
        assertEquals(FileCategory.DOCUMENT, FileCategories.of("x", "application/pdf"))
        assertEquals(FileCategory.TORRENT, FileCategories.of("x.torrent", null))
        assertEquals(FileCategory.OTHER, FileCategories.of("x.bin", "application/octet-stream"))
    }
}
