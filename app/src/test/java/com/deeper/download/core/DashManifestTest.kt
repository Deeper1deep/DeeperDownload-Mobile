package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashManifestTest {

    private val vodManifest = """
        <?xml version="1.0" encoding="UTF-8"?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static"
             mediaPresentationDuration="PT0H12M34.5S" minBufferTime="PT1.5S">
          <BaseURL>https://cdn.example.com/vod/movie/</BaseURL>
          <Period>
            <AdaptationSet mimeType="video/mp4" contentType="video">
              <SegmentTemplate media="seg-${'$'}RepresentationID${'$'}-${'$'}Number%05d${'$'}.m4s"
                               initialization="init-${'$'}RepresentationID${'$'}.mp4"
                               timescale="1000" duration="4000" startNumber="1"/>
              <Representation id="v1" bandwidth="4500000" width="1920" height="1080" codecs="avc1.640028"/>
              <Representation id="v2" bandwidth="2200000" width="1280" height="720" codecs="avc1.64001f"/>
            </AdaptationSet>
            <AdaptationSet mimeType="audio/mp4" contentType="audio" lang="en">
              <SegmentTemplate media="aseg-${'$'}Number%05d${'$'}.m4s" initialization="ainit.mp4" timescale="1000" duration="4000"/>
              <Representation id="a1" bandwidth="128000" codecs="mp4a.40.2"/>
            </AdaptationSet>
          </Period>
        </MPD>
    """.trimIndent()

    @Test
    fun staticVodWithTemplateAndDuration() {
        val manifest = parseDashManifest(vodManifest, "https://example.com/manifest.mpd")!!
        assertEquals(1, manifest.periodCount)
        assertEquals(754.5, manifest.durationSeconds!!, 0.001)
        assertEquals(1.5, manifest.minBufferTimeSeconds!!, 0.001)
        assertEquals(2, manifest.videos.size)
        assertEquals(1, manifest.audios.size)

        val v1 = manifest.videos[0]
        assertEquals("v1", v1.id)
        assertEquals(4500000L, v1.bandwidth)
        assertEquals(1080, v1.height)
        assertEquals("avc1.640028", v1.codecs)
        assertEquals("https://cdn.example.com/vod/movie/", v1.baseUrl)

        val template = v1.segments as DashSegmentInfo.Template
        assertEquals("seg-\$RepresentationID\$-\$Number%05d\$.m4s", template.mediaTemplate)
        assertEquals(1000L, template.timescale)
        assertEquals(4000L, template.durationUnits)
        assertEquals(1, template.startNumber)
        assertTrue(template.timeline.isEmpty())

        val audio = manifest.audios[0]
        assertEquals("en", audio.language)
        assertEquals("mp4a.40.2", audio.codecs)
    }

    @Test
    fun templateTimelineResolvesStartTimes() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v1" bandwidth="1000" height="720">
                    <SegmentTemplate media="s-${'$'}Time${'$'}.m4s" initialization="i.mp4" timescale="1000" startNumber="3">
                      <SegmentTimeline>
                        <S t="0" d="4000" r="2"/>
                        <S d="4000"/>
                        <S t="20000" d="2000" r="-1"/>
                      </SegmentTimeline>
                    </SegmentTemplate>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val manifest = parseDashManifest(xml, "https://example.com/m.mpd")!!
        val template = manifest.videos[0].segments as DashSegmentInfo.Template
        assertEquals(3, template.startNumber)
        assertEquals(
            listOf(
                DashTimelineEntry(0, 4000, 2),
                DashTimelineEntry(12000, 4000, 0),
                DashTimelineEntry(20000, 2000, -1),
            ),
            template.timeline,
        )
    }

    @Test
    fun segmentListResolvesRelativeBaseUrls() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <BaseURL>p1/</BaseURL>
                <AdaptationSet mimeType="video/mp4">
                  <BaseURL>video/</BaseURL>
                  <Representation id="v1" bandwidth="800000" height="720">
                    <BaseURL>720/</BaseURL>
                    <SegmentList>
                      <Initialization sourceURL="init.mp4"/>
                      <SegmentURL media="s1.m4s"/>
                      <SegmentURL media="s2.m4s" mediaRange="100-200"/>
                    </SegmentList>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val manifest = parseDashManifest(xml, "https://example.com/a/b/manifest.mpd")!!
        val video = manifest.videos[0]
        assertEquals("https://example.com/a/b/p1/video/720/", video.baseUrl)
        val list = video.segments as DashSegmentInfo.SegmentList
        assertEquals("https://example.com/a/b/p1/video/720/init.mp4", list.initializationUrl)
        assertEquals(
            listOf(
                DashSegmentUrl("https://example.com/a/b/p1/video/720/s1.m4s", null),
                DashSegmentUrl("https://example.com/a/b/p1/video/720/s2.m4s", "100-200"),
            ),
            list.segments,
        )
    }

    @Test
    fun segmentBaseRepresentation() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <AdaptationSet mimeType="audio/mp4" lang="fr">
                  <Representation id="a1" bandwidth="96000">
                    <BaseURL>https://cdn.example.com/audio.mp4</BaseURL>
                    <SegmentBase>
                      <Initialization sourceURL="https://cdn.example.com/audio-init.mp4"/>
                    </SegmentBase>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val manifest = parseDashManifest(xml, "https://example.com/m.mpd")!!
        val audio = manifest.audios[0]
        assertEquals("fr", audio.language)
        assertEquals("https://cdn.example.com/audio.mp4", audio.baseUrl)
        val base = audio.segments as DashSegmentInfo.SegmentBase
        assertEquals("https://cdn.example.com/audio-init.mp4", base.initializationUrl)
    }

    @Test
    fun missingFieldsDefaultGracefully() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet>
                  <Representation id="v1" mimeType="video/mp4"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val manifest = parseDashManifest(xml, "https://example.com/m.mpd")!!
        assertNull(manifest.durationSeconds)
        val video = manifest.videos[0]
        assertEquals(0L, video.bandwidth)
        assertNull(video.height)
        assertNull(video.codecs)
        assertEquals(DashSegmentInfo.None, video.segments)
        assertEquals("https://example.com/m.mpd", video.baseUrl)
    }

    @Test
    fun onlyTheFirstPeriodIsExpanded() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="first" bandwidth="1" height="360"/>
                </AdaptationSet>
              </Period>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="second" bandwidth="2" height="720"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val manifest = parseDashManifest(xml, "https://example.com/m.mpd")!!
        assertEquals(2, manifest.periodCount)
        assertEquals(listOf("first"), manifest.videos.map { it.id })
    }

    @Test
    fun malformedXmlIsNull() {
        assertNull(parseDashManifest("<MPD><unclosed", "https://example.com/m.mpd"))
        assertNull(parseDashManifest("<html><body/></html>", "https://example.com/m.mpd"))
        assertNull(parseDashManifest("", "https://example.com/m.mpd"))
        assertNull(parseDashManifest("not xml at all", "https://example.com/m.mpd"))
    }

    @Test
    fun isoDurations() {
        assertEquals(3723.5, parseIsoDurationSeconds("PT1H2M3.5S")!!, 0.001)
        assertEquals(93600.0, parseIsoDurationSeconds("P1DT2H")!!, 0.001)
        assertEquals(1.5, parseIsoDurationSeconds("PT1.5S")!!, 0.001)
        assertNull(parseIsoDurationSeconds("nonsense"))
        assertNull(parseIsoDurationSeconds(null))
    }

    @Test
    fun templateExpansion() {
        assertEquals(
            "chunk-00007-12000.m4s",
            expandDashTemplate("chunk-\$Number%05d\$-\$Time\$.m4s", number = 7, time = 12000),
        )
        assertEquals("init-v1.mp4", expandDashTemplate("init-\$RepresentationID\$.mp4", representationId = "v1"))
        assertEquals("\$price-128000", expandDashTemplate("\$\$price-\$Bandwidth\$", bandwidth = 128000))
        assertEquals("s-\$Number\$.m4s", expandDashTemplate("s-\$Number\$.m4s"))
    }

    @Test
    fun pickBestRespectsTheHeightCap() {
        val manifest = parseDashManifest(vodManifest, "https://example.com/manifest.mpd")!!
        val (video720, audio) = pickBestVideoAndAudio(manifest, maxHeight = 720)
        assertEquals("v2", video720?.id)
        assertEquals("a1", audio?.id)
        val (video1080, _) = pickBestVideoAndAudio(manifest, maxHeight = 1080)
        assertEquals("v1", video1080?.id)
        // Cap below everything: the shortest video is the closest available.
        val (video144, _) = pickBestVideoAndAudio(manifest, maxHeight = 144)
        assertEquals("v2", video144?.id)
    }

    @Test
    fun pickBestAudioPrefersLanguage() {
        fun audio(id: String, lang: String?, bw: Long) = DashRepresentation(
            id = id, bandwidth = bw, codecs = null, mimeType = "audio/mp4",
            width = null, height = null, language = lang, baseUrl = null,
            segments = DashSegmentInfo.None,
        )
        val manifest = DashManifest(
            periodCount = 1, durationSeconds = null, minBufferTimeSeconds = null,
            videos = emptyList(),
            audios = listOf(audio("en-hi", "en", 192000), audio("fr-lo", "fr", 96000)),
        )
        val (_, preferred) = pickBestVideoAndAudio(manifest, maxHeight = 720, preferredAudioLanguage = "fr")
        assertEquals("fr-lo", preferred?.id)
        val (_, fallback) = pickBestVideoAndAudio(manifest, maxHeight = 720, preferredAudioLanguage = "de")
        assertEquals("en-hi", fallback?.id)
        val (noVideo, _) = pickBestVideoAndAudio(manifest, maxHeight = 720)
        assertNull(noVideo)
    }
}
