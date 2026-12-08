package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DashPlanTest {

    private val url = "https://example.com/v/manifest.mpd"

    private fun mpd(body: String, attrs: String = """type="static" mediaPresentationDuration="PT8S"""") =
        parseDashManifest("<MPD $attrs><Period>$body</Period></MPD>", url)!!

    private fun video(inner: String, id: String = "v", height: Int = 720, extra: String = "") =
        """<AdaptationSet mimeType="video/mp4">$extra<Representation id="$id" bandwidth="800000" height="$height">$inner</Representation></AdaptationSet>"""

    private val audio =
        """<AdaptationSet mimeType="audio/mp4"><Representation id="a" bandwidth="128000"><BaseURL>a.m4a</BaseURL></Representation></AdaptationSet>"""

    private fun urls(track: DashTrack) = track.pieces.map { it.url.substringAfter("/v/") }

    @Test
    fun templateByDurationAsksForExactlyTheSegmentsThatExist() {
        val m = mpd(video("""<SegmentTemplate media="s${'$'}Number${'$'}.m4s" initialization="i.mp4" duration="4" startNumber="1"/>"""))
        val track = dashTrack(m.videos[0], m.durationSeconds)
        assertEquals(listOf("i.mp4", "s1.m4s", "s2.m4s"), urls(track))
    }

    @Test
    fun timelineWithOpenRepeatRunsToTheEnd() {
        val m = mpd(
            video(
                """<SegmentTemplate media="s${'$'}Time${'$'}.m4s" timescale="10"><SegmentTimeline><S t="0" d="20" r="-1"/></SegmentTimeline></SegmentTemplate>""",
            ),
        )
        assertEquals(listOf("s0.m4s", "s20.m4s", "s40.m4s", "s60.m4s"), urls(dashTrack(m.videos[0], m.durationSeconds)))
    }

    @Test
    fun templateAttributesAreInheritedFromTheAdaptationSet() {
        val m = mpd(
            video(
                """<SegmentTemplate startNumber="5"/>""",
                extra = """<SegmentTemplate media="s${'$'}Number${'$'}.m4s" duration="8"/>""",
            ),
        )
        assertEquals(listOf("s5.m4s"), urls(dashTrack(m.videos[0], m.durationSeconds)))
    }

    @Test
    fun segmentListKeepsByteRanges() {
        val m = mpd(
            video(
                """<BaseURL>all.mp4</BaseURL><SegmentList><Initialization range="0-99"/><SegmentURL mediaRange="100-199"/><SegmentURL mediaRange="200-299"/></SegmentList>""",
            ),
        )
        val track = dashTrack(m.videos[0], m.durationSeconds)
        assertEquals(listOf("0-99", "100-199", "200-299"), track.pieces.map { it.range })
    }

    @Test
    fun segmentBaseIsOneWholeFile() {
        val m = mpd(video("""<BaseURL>all.mp4</BaseURL><SegmentBase indexRange="100-200"/>"""))
        val track = dashTrack(m.videos[0], m.durationSeconds)
        assertEquals(true, track.singleFile)
        assertEquals(listOf("all.mp4"), urls(track))
    }

    @Test
    fun choicesPairPictureWithSoundAndCanBeFoundAgain() {
        val m = mpd(video("<BaseURL>v.mp4</BaseURL>") + audio)
        val choice = dashChoices(m).single()
        assertEquals("720p", choice.label)
        assertEquals("mp4", choice.extension)
        val tracks = selectDashTracks(m, choice.key)!!
        assertEquals("v", tracks.first?.id)
        assertEquals("a", tracks.second?.id)
        assertNull(selectDashTracks(m, "dash:gone|a"))
    }

    @Test
    fun liveProtectedAndMultiPeriodAreRefused() {
        val plain = video("<BaseURL>v.mp4</BaseURL>")
        assertEquals(DashProblem.LIVE, dashProblem(mpd(plain, """type="dynamic"""")))
        val drm = video("<BaseURL>v.mp4</BaseURL>", extra = """<ContentProtection schemeIdUri="urn:mpeg:dash:mp4protection:2011"/>""")
        assertEquals(DashProblem.PROTECTED, dashProblem(mpd(drm)))
        // A clear sound track does not make a protected picture downloadable as "audio only".
        assertEquals(DashProblem.PROTECTED, dashProblem(mpd(drm + audio)))
        val two = parseDashManifest("<MPD><Period>$plain</Period><Period>$plain</Period></MPD>", url)!!
        assertEquals(DashProblem.MULTI_PERIOD, dashProblem(two))
    }

    @Test
    fun hostileValuesAreRejected() {
        val file = mpd(video("""<SegmentList><SegmentURL media="file:///etc/passwd"/></SegmentList>"""))
        assertThrows(DashPlanException::class.java) { dashTrack(file.videos[0], 8.0) }
        val huge = mpd(video("""<SegmentTemplate media="s${'$'}Number${'$'}" duration="1" timescale="1000000"/>"""))
        assertThrows(DashPlanException::class.java) { dashTrack(huge.videos[0], 8.0) }
        val deep = "<MPD>" + "<a>".repeat(5000) + "</a>".repeat(5000) + "</MPD>"
        assertNull(parseDashManifest(deep, url))
    }
}
