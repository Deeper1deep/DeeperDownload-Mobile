package com.deeper.download.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentProgressTest {

    private fun live(
        state: EngineState = EngineState.DOWNLOADING,
        paused: Boolean = false,
        hasError: Boolean = false,
        wanted: Long = 1_000,
        done: Long = 400,
        rate: Long = 100,
        uploaded: Long = 0,
        downloaded: Long = 0,
    ) = TorrentLive(state, paused, hasError, wanted, done, rate, peers = 3, seeds = 1, uploadedBytes = uploaded, downloadedBytes = downloaded)

    private fun record(phase: TorrentPhase = TorrentPhase.DOWNLOADING, done: Long = 0) =
        TorrentRecord("0123456789abcdef0123456789abcdef01234567", "N", phase = phase, totalBytes = 1_000, doneBytes = done)

    @Test
    fun stateNamesMap() {
        assertEquals(EngineState.DOWNLOADING, EngineState.fromName("DOWNLOADING"))
        assertEquals(EngineState.SEEDING, EngineState.fromName("SEEDING"))
        assertEquals(EngineState.UNKNOWN, EngineState.fromName(null))
        assertEquals(EngineState.UNKNOWN, EngineState.fromName("not a state"))
        assertEquals(EngineState.UNKNOWN, EngineState.fromName("downloading")) // names are exact
        assertTrue(EngineState.FINISHED.isDownloadComplete)
        assertTrue(EngineState.SEEDING.isDownloadComplete)
        assertFalse(EngineState.DOWNLOADING.isDownloadComplete)
    }

    @Test
    fun remainingNeverNegative() {
        assertEquals(600L, live(done = 400).remainingBytes)
        assertEquals(0L, live(done = 1_000).remainingBytes)
        assertEquals(0L, live(done = 1_500).remainingBytes)
    }

    @Test
    fun phaseMapping() {
        assertEquals(TorrentPhase.FETCHING_METADATA, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.DOWNLOADING_METADATA)))
        assertEquals(TorrentPhase.CHECKING, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.CHECKING_FILES)))
        assertEquals(TorrentPhase.CHECKING, TorrentProgress.phaseFor(TorrentPhase.FETCHING_METADATA, live(EngineState.CHECKING_RESUME_DATA)))
        assertEquals(TorrentPhase.DOWNLOADING, TorrentProgress.phaseFor(TorrentPhase.CHECKING, live(EngineState.DOWNLOADING)))
        assertEquals(TorrentPhase.PAUSED, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(paused = true)))
        // An unknown state leaves the phase alone.
        assertEquals(TorrentPhase.CHECKING, TorrentProgress.phaseFor(TorrentPhase.CHECKING, live(EngineState.UNKNOWN)))
    }

    @Test
    fun finishedAndErrorWin() {
        // A finished download that reached the seed ratio is exported.
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.FINISHED, uploaded = 1_000, downloaded = 1_000)))
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.SEEDING, uploaded = 2_000, downloaded = 1_000)))
        // Reaching the ratio wins over "paused": it is still exported.
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.PAUSED, live(EngineState.SEEDING, paused = true, uploaded = 1_000, downloaded = 1_000)))
        assertEquals(TorrentPhase.ERROR, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(hasError = true)))
        // But an error does not beat a finished download's next step either: error is checked first.
        assertEquals(TorrentPhase.ERROR, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.SEEDING, hasError = true, uploaded = 1_000, downloaded = 1_000)))
    }

    @Test
    fun finishedTorrentSeedsUntilTheRatioIsReached() {
        // Complete, ratio not reached: keep running as DOWNLOADING, never EXPORTING.
        assertEquals(TorrentPhase.DOWNLOADING, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.SEEDING, uploaded = 0, downloaded = 1_000)))
        assertEquals(TorrentPhase.DOWNLOADING, TorrentProgress.phaseFor(TorrentPhase.CHECKING, live(EngineState.FINISHED, uploaded = 999, downloaded = 1_000)))
        // Exactly the ratio ends seeding.
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.DOWNLOADING, live(EngineState.SEEDING, uploaded = 1_000, downloaded = 1_000)))
        // A paused seeding torrent stays paused until the user resumes it.
        assertEquals(TorrentPhase.PAUSED, TorrentProgress.phaseFor(TorrentPhase.PAUSED, live(EngineState.SEEDING, paused = true, uploaded = 10, downloaded = 1_000)))
        // A paused handle on a live record (just added to the session) leaves the phase alone.
        assertEquals(TorrentPhase.CHECKING, TorrentProgress.phaseFor(TorrentPhase.CHECKING, live(EngineState.SEEDING, paused = true, uploaded = 10, downloaded = 1_000)))
    }

    @Test
    fun seedingStateAndRatio() {
        val l = live(EngineState.SEEDING, uploaded = 500, downloaded = 1_000)
        assertTrue(l.seeding)
        assertEquals(0.5, l.ratio, 1e-9)
        assertTrue(live(EngineState.FINISHED).seeding)
        assertFalse(live(EngineState.SEEDING, paused = true).seeding)
        assertFalse(live(EngineState.SEEDING, hasError = true).seeding)
        assertFalse(live(EngineState.DOWNLOADING).seeding)
    }

    @Test
    fun shareRatioRules() {
        assertEquals(0.5, TorrentProgress.shareRatio(500, 1_000, 9_999), 1e-9)
        assertEquals(2.0, TorrentProgress.shareRatio(2_000, 1_000, 0), 1e-9)
        // Nothing downloaded: the torrent's size stands in, so it is never infinite.
        assertEquals(0.25, TorrentProgress.shareRatio(250, 0, 1_000), 1e-9)
        assertEquals(0.0, TorrentProgress.shareRatio(100, 0, 0), 1e-9) // neither is known
        assertEquals(0.0, TorrentProgress.shareRatio(-5, 1_000, 1_000), 1e-9) // negative counts as 0
    }

    @Test
    fun exportingAndCompletedAreSticky() {
        assertEquals(TorrentPhase.COMPLETED, TorrentProgress.phaseFor(TorrentPhase.COMPLETED, live(hasError = true)))
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.EXPORTING, live(EngineState.DOWNLOADING)))
        assertEquals(TorrentPhase.EXPORTING, TorrentProgress.phaseFor(TorrentPhase.EXPORTING, live(paused = true)))
    }

    @Test
    fun etaRules() {
        assertEquals(0L, TorrentProgress.etaSeconds(remainingBytes = 0, bytesPerSecond = 100))
        assertEquals(0L, TorrentProgress.etaSeconds(remainingBytes = -50, bytesPerSecond = 100))
        assertNull(TorrentProgress.etaSeconds(remainingBytes = 100, bytesPerSecond = 0))   // zero speed: unknowable
        assertNull(TorrentProgress.etaSeconds(remainingBytes = 100, bytesPerSecond = -10)) // negative speed: unknowable
        assertEquals(10L, TorrentProgress.etaSeconds(remainingBytes = 1_000, bytesPerSecond = 100))
        assertEquals(11L, TorrentProgress.etaSeconds(remainingBytes = 1_001, bytesPerSecond = 100)) // rounds up
        // Exactly 30 days is still shown; beyond it the estimate is meaningless.
        val thirtyDays = 30L * 24 * 3600
        assertEquals(thirtyDays, TorrentProgress.etaSeconds(remainingBytes = thirtyDays, bytesPerSecond = 1))
        assertNull(TorrentProgress.etaSeconds(remainingBytes = thirtyDays + 1, bytesPerSecond = 1))
        // Huge sizes do not overflow: 8 EiB at 1 GiB/s is far beyond the cap.
        assertNull(TorrentProgress.etaSeconds(remainingBytes = Long.MAX_VALUE, bytesPerSecond = 1_073_741_824))
    }

    @Test
    fun shouldSaveRules() {
        val base = record(done = 100)
        // A phase change saves at once, whatever the clock says.
        assertTrue(TorrentProgress.shouldSave(base, base.copy(phase = TorrentPhase.PAUSED), 1_000, 1_001))
        // A name or size change also saves at once.
        assertTrue(TorrentProgress.shouldSave(base, base.copy(name = "M"), 1_000, 1_001))
        assertTrue(TorrentProgress.shouldSave(base, base.copy(totalBytes = 2_000), 1_000, 1_001))
        // Only progress changed, inside the interval: wait.
        assertFalse(TorrentProgress.shouldSave(base, base.copy(doneBytes = 200), 1_000, 1_000 + 4_999))
        // Interval reached: save.
        assertTrue(TorrentProgress.shouldSave(base, base.copy(doneBytes = 200), 1_000, 1_000 + 5_000))
        // Nothing changed: never save.
        assertFalse(TorrentProgress.shouldSave(base, base, 1_000, 999_999))
        // A backwards clock must not block saving.
        assertTrue(TorrentProgress.shouldSave(base, base.copy(doneBytes = 200), 5_000, 4_000))
    }

    @Test
    fun smootherAveragesAndClamps() {
        val half = SpeedSmoother(0.5)
        assertEquals(100L, half.add(100))  // first reading as-is
        assertEquals(150L, half.add(200))
        assertEquals(75L, half.add(0))
        half.reset()
        assertEquals(40L, half.add(40))    // after reset the next reading is as-is again

        val raw = SpeedSmoother(1.0)       // no smoothing
        assertEquals(10L, raw.add(10))
        assertEquals(999L, raw.add(999))

        val clamp = SpeedSmoother(0.3)
        assertEquals(0L, clamp.add(-500))  // negative readings count as 0

        assertThrows(IllegalArgumentException::class.java) { SpeedSmoother(0.0) }
        assertThrows(IllegalArgumentException::class.java) { SpeedSmoother(1.5) }
    }
}
