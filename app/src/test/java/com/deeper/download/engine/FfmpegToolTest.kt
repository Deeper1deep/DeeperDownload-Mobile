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
}
