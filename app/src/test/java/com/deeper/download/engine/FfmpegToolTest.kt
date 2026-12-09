package com.deeper.download.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FfmpegToolTest {
    @Test
    fun joinCopiesStreamsIntoTheChosenContainer() {
        val args = FfmpegTool.joinArgs(File("/t/v"), File("/t/a"), File("/t/o"), FfmpegTool.Container.WEBM).toList()
        assertEquals("copy", args[args.indexOf("-c") + 1])
        assertEquals("webm", args[args.indexOf("-f") + 1])
        assertEquals("/t/o", args.last())
    }

    @Test
    fun mp3UsesLameAndDropsPicture() {
        val args = FfmpegTool.mp3Args(File("/t/a"), File("/t/o")).toList()
        assertTrue("-vn" in args)
        assertEquals("libmp3lame", args[args.indexOf("-c:a") + 1])
        assertEquals("mp3", args[args.indexOf("-f") + 1])
    }

    @Test
    fun trimKeepsTheRangeWithoutReencoding() {
        val args = FfmpegTool.trimArgs(File("/t/i.mp4"), File("/t/o.mp4"), 10_500, 70_000).toList()
        assertEquals("10.500", args[args.indexOf("-ss") + 1])
        assertEquals("59.500", args[args.indexOf("-t") + 1])
        assertEquals("copy", args[args.indexOf("-c") + 1])
        assertTrue(args.indexOf("-ss") < args.indexOf("-i"))
        val open = FfmpegTool.trimArgs(File("/t/i.mp4"), File("/t/o.mp4"), 0, 0).toList()
        assertTrue("-ss" !in open && "-t" !in open)
    }

    @Test
    fun `a merge that writes nothing for the stall limit counts as stuck`() {
        assertTrue(!FfmpegTool.isStalled(lastChangeMs = 1_000, nowMs = 1_000 + FfmpegTool.STALL_MS - 1))
        assertTrue(FfmpegTool.isStalled(lastChangeMs = 1_000, nowMs = 1_000 + FfmpegTool.STALL_MS))
    }
}
