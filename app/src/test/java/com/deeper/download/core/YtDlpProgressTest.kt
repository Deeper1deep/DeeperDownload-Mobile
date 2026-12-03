package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpProgressTest {

    @Test
    fun theStandardLine() {
        val p = parseYtDlpProgress("[download]  45.2% of  120.5MiB at    2.3MiB/s ETA 00:31")!!
        assertEquals(45.2, p.percent!!, 0.001)
        assertEquals(126_353_408L, p.totalBytes)          // 120.5 MiB
        assertEquals(2_411_724L, p.speedBps)              // 2.3 MiB/s, truncated
        assertEquals(31, p.etaSeconds)
        assertEquals(YtStage.DOWNLOADING, p.stage)
        assertEquals((126_353_408L * 45.2 / 100).toLong(), p.downloadedBytes)
    }

    @Test
    fun kibAndGibSizes() {
        val kib = parseYtDlpProgress("[download]  10.0% of   512KiB at  100.0KiB/s ETA 00:05")!!
        assertEquals(524_288L, kib.totalBytes)
        assertEquals(102_400L, kib.speedBps)
        assertEquals(5, kib.etaSeconds)

        val gib = parseYtDlpProgress("[download]  99.9% of    1.5GiB at   10.0MiB/s ETA 00:01")!!
        assertEquals(1_610_612_736L, gib.totalBytes)
    }

    @Test
    fun unknownSpeedAndEta() {
        val p = parseYtDlpProgress("[download]  12.3% of   10.0MiB at Unknown ETA Unknown")!!
        assertEquals(12.3, p.percent!!, 0.001)
        assertNull(p.speedBps)
        assertNull(p.etaSeconds)

        val p2 = parseYtDlpProgress("[download]  12.3% of   10.0MiB at Unknown B/s ETA Unknown")!!
        assertNull(p2.speedBps)
        assertNull(p2.etaSeconds)
    }

    @Test
    fun fragments() {
        val p = parseYtDlpProgress("[download] Downloading fragment 3 of 12")!!
        assertEquals(3, p.fragmentIndex)
        assertEquals(12, p.fragmentCount)
        assertEquals(YtStage.DOWNLOADING, p.stage)
        assertNull(p.percent)
    }

    @Test
    fun hundredPercentAndStages() {
        val done = parseYtDlpProgress("[download] 100% of   10.0MiB in 00:00:05")!!
        assertEquals(100.0, done.percent!!, 0.001)
        assertEquals(done.totalBytes, done.downloadedBytes)

        assertEquals(YtStage.MERGING, parseYtDlpProgress("[Merger] Merging formats into \"/dl/My Video.mp4\"")!!.stage)
        assertEquals(YtStage.POSTPROCESSING, parseYtDlpProgress("[ExtractAudio] Destination: /dl/Song.mp3")!!.stage)
        assertEquals(YtStage.POSTPROCESSING, parseYtDlpProgress("[EmbedSubtitle] Embedding subtitles in '/dl/v.mp4'")!!.stage)
        assertEquals(YtStage.DOWNLOADING, parseYtDlpProgress("[download] Destination: /dl/v.mp4")!!.stage)
    }

    @Test
    fun unrelatedLinesReturnNull() {
        assertNull(parseYtDlpProgress("[youtube] Extracting URL: https://video.example.com/watch?v=1"))
        assertNull(parseYtDlpProgress("WARNING: something odd"))
        assertNull(parseYtDlpProgress(""))
        assertTrue(parseYtSize("900B") == 900L)
        assertNull(parseYtSize("soon"))
    }
}
