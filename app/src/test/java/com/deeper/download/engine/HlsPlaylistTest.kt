package com.deeper.download.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistTest {
    private val base = "https://cdn.example.com/video/master.m3u8"

    private val master = """
        #EXTM3U
        #EXT-X-VERSION:6
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
        360/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
        720/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
        https://other.example.com/1080/index.m3u8
        #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=100000,URI="iframe.m3u8"
    """.trimIndent()

    @Test
    fun listsQualityLevelsBestFirstAndResolvesAddresses() {
        val m = HlsPlaylist.parse(master, base) as HlsPlaylist.Master
        assertEquals(listOf(1080, 720, 360), m.variants.map { it.height })
        assertEquals("https://cdn.example.com/video/720/index.m3u8", m.variants[1].url)
        assertEquals("https://other.example.com/1080/index.m3u8", m.variants[0].url)
        assertEquals("720p", m.variants[1].label)
        assertEquals(2_800_000L, m.variants[1].bandwidth)
    }

    @Test
    fun estimatesSizeFromBitrateAndDuration() {
        val v = HlsVariant("u", bandwidth = 8_000_000, width = 1920, height = 1080, separateAudio = false)
        assertEquals(60_000_000L, v.estimatedBytes(60.0))
        assertEquals(-1L, v.estimatedBytes(0.0))
    }

    @Test
    fun audioOnlyLevelsAreLabelledByBitrate() {
        val m = HlsPlaylist.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS=\"mp4a.40.2\"\naudio.m3u8", base) as HlsPlaylist.Master
        assertTrue(m.variants.single().isAudioOnly)
        assertEquals("128 kbps", m.variants.single().label)
    }

    @Test
    fun noticesVideoWhoseSoundIsAStreamOfItsOwn() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="en",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            v720.m3u8
        """.trimIndent()
        val m = HlsPlaylist.parse(text, base) as HlsPlaylist.Master
        assertTrue(m.variants.single().separateAudio)
    }

    @Test
    fun audioGroupWithoutItsOwnAddressMeansSoundIsInsideTheVideo() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="en"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            v720.m3u8
        """.trimIndent()
        val m = HlsPlaylist.parse(text, base) as HlsPlaylist.Master
        assertFalse(m.variants.single().separateAudio)
    }

    @Test
    fun readsAMediaPlaylist() {
        val text = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXT-X-MEDIA-SEQUENCE:5
            #EXTINF:9.5,
            seg1.ts
            #EXTINF:10.0,title
            seg2.ts
            #EXTINF:4.5,
            https://cdn2.example.com/seg3.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = HlsPlaylist.parse(text, "https://cdn.example.com/video/720/index.m3u8") as HlsPlaylist.Media
        assertEquals(3, p.segments.size)
        assertEquals("https://cdn.example.com/video/720/seg1.ts", p.segments[0].url)
        assertEquals("https://cdn2.example.com/seg3.ts", p.segments[2].url)
        assertEquals(24.0, p.durationSeconds, 0.001)
        assertEquals(5L, p.firstSequence)
        assertTrue(p.ended)
        assertTrue(p.supported)
        assertEquals(HlsPlaylist.Encryption.NONE, p.encryption)
    }

    @Test
    fun liveStreamsAreNotSupported() {
        val p = HlsPlaylist.parse("#EXTM3U\n#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts", base) as HlsPlaylist.Media
        assertFalse(p.ended)
        assertFalse(p.supported)
    }

    @Test
    fun readsPlainAesEncryption() {
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00000000000000000000000000000001
            #EXTINF:6,
            a.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = HlsPlaylist.parse(text, base) as HlsPlaylist.Media
        assertEquals(HlsPlaylist.Encryption.AES_128, p.encryption)
        assertEquals("https://cdn.example.com/video/key.bin", p.keyUrl)
        assertEquals("0x00000000000000000000000000000001", p.ivHex)
        assertTrue(p.supported)
    }

    @Test
    fun sampleAesAndKeyRotationAreRefused() {
        val sample = HlsPlaylist.parse(
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST", base,
        ) as HlsPlaylist.Media
        assertFalse(sample.supported)

        val rotating = HlsPlaylist.parse(
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k1\"\n#EXTINF:6,\na.ts\n#EXT-X-KEY:METHOD=AES-128,URI=\"k2\"\n#EXTINF:6,\nb.ts\n#EXT-X-ENDLIST", base,
        ) as HlsPlaylist.Media
        assertTrue(rotating.keyChanges)
        assertFalse(rotating.supported)
    }

    @Test
    fun readsTheInitSegmentOfFragmentedMp4() {
        val text = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:6,\na.m4s\n#EXT-X-ENDLIST"
        val p = HlsPlaylist.parse(text, base) as HlsPlaylist.Media
        assertEquals("https://cdn.example.com/video/init.mp4", p.initSegmentUrl)
        assertTrue(p.supported)
    }

    @Test
    fun byteRangesAreRefused() {
        val p = HlsPlaylist.parse("#EXTM3U\n#EXTINF:6,\n#EXT-X-BYTERANGE:1000@0\nall.ts\n#EXT-X-ENDLIST", base) as HlsPlaylist.Media
        assertTrue(p.usesByteRanges)
        assertFalse(p.supported)
    }

    @Test
    fun signedQueryIsInheritedByRelativeReferencesOnly() {
        val signedBase = "https://cdn.example.com/a/master.m3u8?token=abc"
        val masterText = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            v/720.m3u8
        """.trimIndent()
        val m = HlsPlaylist.parse(masterText, signedBase) as HlsPlaylist.Master
        assertEquals("https://cdn.example.com/a/v/720.m3u8?token=abc", m.variants.single().url)

        val mediaText = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00000000000000000000000000000001
            #EXTINF:6,
            s0.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val media = HlsPlaylist.parse(mediaText, signedBase) as HlsPlaylist.Media
        assertEquals("https://cdn.example.com/a/s0.ts?token=abc", media.segments.single().url)
        assertEquals("https://cdn.example.com/a/key.bin?token=abc", media.keyUrl)
    }

    @Test
    fun absoluteReferencesAndOwnQueriesKeepTheirOwnQuery() {
        val signedBase = "https://cdn.example.com/a/master.m3u8?token=abc"
        val masterText = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            https://cdn.example.com/a/v.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720
            https://other.example.com/v.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            v2.m3u8?token=own
        """.trimIndent()
        val m = HlsPlaylist.parse(masterText, signedBase) as HlsPlaylist.Master
        val byHeight = m.variants.associateBy { it.height }
        // Absolute references never inherit, even on the same host.
        assertEquals("https://cdn.example.com/a/v.m3u8", byHeight[360]?.url)
        assertEquals("https://other.example.com/v.m3u8", byHeight[720]?.url)
        // A relative reference with its own query keeps it.
        assertEquals("https://cdn.example.com/a/v2.m3u8?token=own", byHeight[1080]?.url)
    }

    @Test
    fun ivRotationIsRecordedPerSegment() {
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="k",IV=0x00000000000000000000000000000001
            #EXTINF:6,
            a.ts
            #EXT-X-KEY:METHOD=AES-128,URI="k",IV=0x00000000000000000000000000000002
            #EXTINF:6,
            b.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = HlsPlaylist.parse(text, base) as HlsPlaylist.Media
        assertFalse("same-key IV rotation is not a key change", p.keyChanges)
        assertTrue(p.supported)
        assertEquals(
            listOf("0x00000000000000000000000000000001", "0x00000000000000000000000000000002"),
            p.segmentIvs,
        )
        assertEquals(0x02.toByte(), HlsDownloader.ivFor(p, 1)[15])
    }

    @Test
    fun initSectionChangeIsUnsupported() {
        val text = """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6,
            a.m4s
            #EXT-X-MAP:URI="init2.mp4"
            #EXTINF:6,
            b.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = HlsPlaylist.parse(text, base) as HlsPlaylist.Media
        assertTrue(p.initChanges)
        assertFalse(p.supported)
    }

    @Test
    fun notAPlaylist() {
        assertNull(HlsPlaylist.parse("<html></html>", base))
        assertNotNull(HlsPlaylist.parse("\uFEFF#EXTM3U\n", base))
    }
}

class HlsPlaylistAudioUrlsTest {
    @Test
    fun masterListsItsSeparateAudioPlaylists() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="en",URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="sub",NAME="en",URI="subs/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO="aud"
            v360/index.m3u8
        """.trimIndent()
        val master = HlsPlaylist.parse(text, "https://cdn.example.com/v/master.m3u8") as HlsPlaylist.Master
        assertEquals(listOf("https://cdn.example.com/v/audio/en.m3u8"), master.audioUrls)
    }

    @Test
    fun masterListsSubtitlePlaylistsAndFlagsSeparateAudioOnly() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="sub",NAME="en",URI="subs/en.m3u8?token=abc"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="en",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            v720.m3u8
        """.trimIndent()
        val master = HlsPlaylist.parse(text, "https://cdn.example.com/v/master.m3u8?token=abc") as HlsPlaylist.Master
        assertEquals(listOf("https://cdn.example.com/v/subs/en.m3u8?token=abc"), master.subtitleUrls)
        assertTrue("the only variant needs separate audio", master.needsSeparateAudio)
        assertTrue(master.variants.single().separateAudio)
    }
}
