package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpCommandTest {

    private fun argsAfter(args: List<String>, flag: String): String? {
        val i = args.indexOf(flag)
        return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
    }

    @Test
    fun mergeFormatWithHeightCap() {
        val args = buildYtDlpArgs(
            YtDlpOptions(url = "https://video.example.com/watch?v=1", outputDir = "/dl", title = "My Video", maxHeight = 1080),
        )
        assertEquals("bestvideo[height<=1080]+bestaudio/best", argsAfter(args, "-f"))
        assertEquals("/dl/My Video.%(ext)s", argsAfter(args, "-o"))
        assertEquals("https://video.example.com/watch?v=1", args.last())
        assertTrue(args.contains("--newline"))
    }

    @Test
    fun bestAndExplicitFormats() {
        val best = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T"))
        assertEquals("bestvideo+bestaudio/best", argsAfter(best, "-f"))

        val explicit = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", maxHeight = 720, formatId = "137+140"))
        assertEquals("137+140", argsAfter(explicit, "-f"))
    }

    @Test
    fun audioOnlyMp3AndM4a() {
        val mp3 = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "Song", audioOnly = true))
        assertEquals("bestaudio/best", argsAfter(mp3, "-f"))
        assertEquals("mp3", argsAfter(mp3, "--audio-format"))
        assertTrue(mp3.contains("-x"))

        val m4a = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "Song", audioOnly = true, audioFormat = "m4a"))
        assertEquals("m4a", argsAfter(m4a, "--audio-format"))
    }

    @Test
    fun subtitles() {
        val subs = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", subtitles = listOf("en", "ar")))
        assertEquals("en,ar", argsAfter(subs, "--sub-langs"))
        assertTrue(subs.contains("--write-subs"))

        val all = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", allSubtitles = true))
        assertTrue(all.contains("--write-all-subs"))
        assertFalse(all.contains("--sub-langs"))

        val none = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T"))
        assertFalse(none.contains("--write-subs"))
    }

    @Test
    fun headersAndCookiesAreSingleArguments() {
        val args = buildYtDlpArgs(
            YtDlpOptions(
                url = "https://video.example.com/watch?v=1&t=5s",
                outputDir = "/dl",
                title = "T",
                referer = "https://video.example.com/page?a=1&b=2",
                userAgent = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36",
                cookiesFile = "/data/cookies file.txt",
            ),
        )
        assertEquals("https://video.example.com/page?a=1&b=2", argsAfter(args, "--referer"))
        assertEquals("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36", argsAfter(args, "--user-agent"))
        // A path with a space stays ONE argument: the list form needs no shell escaping.
        assertEquals("/data/cookies file.txt", argsAfter(args, "--cookies"))
        assertEquals("https://video.example.com/watch?v=1&t=5s", args.last())
    }

    @Test
    fun playlistRangeItemsAndSingle() {
        val range = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", playlistStart = 2, playlistEnd = 5))
        assertEquals("2", argsAfter(range, "--playlist-start"))
        assertEquals("5", argsAfter(range, "--playlist-end"))

        val items = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", playlistItems = "1-3,7"))
        assertEquals("1-3,7", argsAfter(items, "--playlist-items"))

        val single = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", singleVideo = true, playlistStart = 2))
        assertTrue(single.contains("--no-playlist"))
        assertFalse(single.contains("--playlist-start"))
    }

    @Test
    fun rateLimit() {
        val args = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T", rateLimitKbps = 500))
        assertEquals("500K", argsAfter(args, "--limit-rate"))
        val none = buildYtDlpArgs(YtDlpOptions(url = "u", outputDir = "/dl", title = "T"))
        assertFalse(none.contains("--limit-rate"))
    }

    @Test
    fun titleIsCleanedAndUnicodeSurvives() {
        val args = buildYtDlpArgs(
            YtDlpOptions(url = "u", outputDir = "/dl/", title = "فيديو: الجزء 1/2 \"خاص\""),
        )
        val template = argsAfter(args, "-o")!!
        // Illegal filename characters are gone, the Arabic words survive,
        // and the whole template is a single argument.
        assertFalse(template.contains(":"))
        assertFalse(template.contains("\""))
        assertTrue(template.startsWith("/dl/"))
        assertTrue(template.contains("فيديو"))
        assertTrue(template.endsWith(".%(ext)s"))
        assertEquals(1, args.count { it == template })
    }
}
