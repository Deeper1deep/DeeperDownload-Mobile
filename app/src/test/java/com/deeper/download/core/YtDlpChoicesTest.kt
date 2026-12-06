package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpChoicesTest {
    private fun combined(id: String, h: Int) = YtFormat(
        formatId = id, ext = "mp4", height = h, vcodec = "avc1.64001f", acodec = "mp4a.40.2",
        protocol = "https", url = "https://cdn.example/$id.mp4",
    )

    private fun pictureOnly(id: String, h: Int) = YtFormat(
        formatId = id, ext = "mp4", height = h, vcodec = "avc1.640028", acodec = "none",
        protocol = "https", url = "https://cdn.example/$id.mp4",
    )

    private val sound = YtFormat(
        formatId = "a1", ext = "m4a", vcodec = "none", acodec = "mp4a.40.2", tbr = 128.0,
        protocol = "https", url = "https://cdn.example/a1.m4a",
    )

    @Test
    fun keepsCombinedFilesAndJoinsTallerPictures() {
        val choices = buildYtChoices(listOf(combined("18", 360), pictureOnly("137", 1080), sound))
        assertTrue(choices.any { it.height == 360 && it.audioUrl == null })
        val joined = choices.firstOrNull { it.height == 1080 }
        assertNotNull(joined)
        assertEquals("https://cdn.example/a1.m4a", joined!!.audioUrl)
    }

    @Test
    fun neverReturnsMoreThanMax() {
        val many = (1..20).map { combined("f$it", 100 * it) }
        assertTrue(buildYtChoices(many, max = 5).size <= 5)
    }

    @Test
    fun pictureOnlyWithoutSoundIsNotOffered() {
        val choices = buildYtChoices(listOf(pictureOnly("137", 1080)))
        assertTrue(choices.none { it.height == 1080 && it.audioUrl == null && !it.isStream })
    }
}
