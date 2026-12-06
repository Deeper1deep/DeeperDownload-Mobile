package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergePairingTest {
    private fun opt(url: String, ext: String, h: Int, video: Boolean, audio: Boolean, bitrate: Int = 1000) =
        YouTubeDownloadOption(
            url = url,
            mimeType = (if (audio) "audio/" else "video/") + (if (ext == "webm") "webm" else "mp4"),
            extension = ext,
            height = h,
            bitrate = bitrate,
            isVideoOnly = video,
            isAudioOnly = audio,
            estimatedBytes = 1000,
            label = "",
        )

    @Test
    fun pairsTallerPictureWithBestSound() {
        val list = listOf(
            opt("c360", "mp4", 360, video = false, audio = false),
            opt("v1080", "mp4", 1080, video = true, audio = false),
            opt("a-low", "m4a", 0, video = false, audio = true, bitrate = 48),
            opt("a-high", "m4a", 0, video = false, audio = true, bitrate = 128),
        )
        val pairs = pairVideoWithAudio(list)
        assertEquals(1, pairs.size)
        assertEquals("v1080", pairs[0].video.url)
        assertEquals("a-high", pairs[0].audio.url)
    }

    @Test
    fun prefersAvcThenKeepsOthersAtOtherHeights() {
        val list = listOf(
            opt("av1-1080", "mp4", 1080, video = true, audio = false).copy(codec = "av01.0.12M.08"),
            opt("avc-1080", "mp4", 1080, video = true, audio = false).copy(codec = "avc1.640028"),
            opt("av1-2160", "mp4", 2160, video = true, audio = false).copy(codec = "av01.0.12M.08"),
            opt("a", "m4a", 0, video = false, audio = true),
        )
        val pairs = pairVideoWithAudio(list)
        assertEquals(listOf("av1-2160", "avc-1080"), pairs.map { it.video.url })
    }

    @Test
    fun webmPictureGetsWebmSound() {
        val list = listOf(
            opt("vp9-1440", "webm", 1440, video = true, audio = false),
            opt("a-m4a", "m4a", 0, video = false, audio = true),
            opt("a-webm", "webm", 0, video = false, audio = true),
        )
        val pairs = pairVideoWithAudio(list)
        assertEquals(1, pairs.size)
        assertEquals("a-webm", pairs[0].audio.url)
    }

    @Test
    fun nothingWithoutM4aSound() {
        val list = listOf(opt("v1080", "mp4", 1080, video = true, audio = false))
        assertTrue(pairVideoWithAudio(list).isEmpty())
    }

    @Test
    fun skipsPicturesNotTallerThanTheCombinedStream() {
        val list = listOf(
            opt("c720", "mp4", 720, video = false, audio = false),
            opt("v480", "mp4", 480, video = true, audio = false),
            opt("a", "m4a", 0, video = false, audio = true),
        )
        assertTrue(pairVideoWithAudio(list).isEmpty())
    }
}
