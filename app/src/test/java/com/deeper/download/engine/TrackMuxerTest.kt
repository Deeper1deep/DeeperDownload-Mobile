package com.deeper.download.engine

import android.os.CancellationSignal
import com.deeper.download.core.MergePlan
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The muxer seam at the level the JVM can exercise: [TrackMuxer.canMerge],
 * [verifyMergedOutput]'s false paths, and [MergeException] for missing
 * or unreadable inputs with the partial output deleted.
 *
 * Real merging — actual media files through MediaExtractor/MediaMuxer,
 * rotation, duration capping, cancellation mid-copy, and playback of
 * the result — cannot run on the JVM (android.jar stubs throw) and is
 * NOT covered here: it needs a device or emulator run. That gap is
 * recorded in IMPLEMENTATION.md; nothing here claims a merge works.
 */
class TrackMuxerTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String, content: String = "not media"): java.io.File {
        val f = tmp.newFile(name)
        f.writeText(content)
        return f
    }

    @Test
    fun canMergeFollowsThePlan() {
        val muxer = MediaMuxerTrackMuxer()
        assertTrue(muxer.canMerge(MergePlan(outputName = "o.mp4", container = "mp4", muxerCanMerge = true, needsExternalMuxer = false, durationMismatchMs = 0)))
        assertFalse(muxer.canMerge(MergePlan(outputName = "o.mkv", container = "mkv", muxerCanMerge = false, needsExternalMuxer = true, durationMismatchMs = 0)))
    }

    @Test
    fun verifyMissingFileIsFalse() {
        assertFalse(verifyMergedOutput(tmp.root.resolve("absent.mp4"), expectedDurationMs = 60_000))
    }

    @Test
    fun verifyEmptyFileIsFalse() {
        assertFalse(verifyMergedOutput(file("empty.mp4", ""), expectedDurationMs = 60_000))
    }

    @Test
    fun verifyNonMediaFileIsFalse() {
        assertFalse(verifyMergedOutput(file("text.mp4"), expectedDurationMs = 60_000))
    }

    @Test
    fun mergeWithMissingVideoThrowsMergeException() = runTest {
        val out = tmp.root.resolve("out.mp4")
        try {
            MediaMuxerTrackMuxer().merge(
                video = tmp.root.resolve("absent.mp4"),
                audio = file("a.m4a"),
                out = out,
                onProgress = {},
                cancel = CancellationSignal(),
            )
            fail("expected MergeException")
        } catch (e: MergeException) {
            assertEquals("Video track is missing or empty", e.message)
        }
        assertFalse(out.exists())
    }

    @Test
    fun mergeWithMissingAudioThrowsMergeException() = runTest {
        val out = tmp.root.resolve("out.mp4")
        try {
            MediaMuxerTrackMuxer().merge(
                video = file("v.mp4"),
                audio = tmp.root.resolve("absent.m4a"),
                out = out,
                onProgress = {},
                cancel = CancellationSignal(),
            )
            fail("expected MergeException")
        } catch (e: MergeException) {
            assertEquals("Audio track is missing or empty", e.message)
        }
        assertFalse(out.exists())
    }

    @Test
    fun mergeWithUnreadableMediaThrowsMergeExceptionAndDeletesOutput() = runTest {
        // On the JVM the android stubs throw from setDataSource; the
        // muxer must surface that as MergeException and leave no
        // partial output behind.
        val out = tmp.root.resolve("out.mp4")
        try {
            MediaMuxerTrackMuxer().merge(
                video = file("v.mp4"),
                audio = file("a.m4a"),
                out = out,
                onProgress = {},
                cancel = CancellationSignal(),
            )
            fail("expected MergeException")
        } catch (e: MergeException) {
            // The stub failure is wrapped; only the type and the
            // deleted output are asserted here.
        }
        assertFalse("partial output must be deleted", out.exists())
    }
}
