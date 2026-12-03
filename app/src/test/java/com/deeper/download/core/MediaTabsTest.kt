package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTabsTest {

    private data class Item(val name: String, val kind: MediaTabKind)

    private fun group(vararg items: Item) = groupMediaByTab(items.toList()) { it.kind }

    @Test
    fun kindMapping() {
        assertEquals(MediaTab.VIDEO, mediaTabFor(MediaTabKind.VIDEO))
        assertEquals(MediaTab.VIDEO, mediaTabFor(MediaTabKind.STREAM))
        assertEquals(MediaTab.AUDIO, mediaTabFor(MediaTabKind.AUDIO))
        assertEquals(MediaTab.OTHER, mediaTabFor(MediaTabKind.IMAGE))
        assertEquals(MediaTab.OTHER, mediaTabFor(MediaTabKind.FILE))
    }

    @Test
    fun groupsKeepDetectionOrderAndTabOrder() {
        val groups = group(
            Item("cover.jpg", MediaTabKind.IMAGE),
            Item("song.mp3", MediaTabKind.AUDIO),
            Item("clip.mp4", MediaTabKind.VIDEO),
            Item("movie.m3u8", MediaTabKind.STREAM),
            Item("notes.pdf", MediaTabKind.FILE),
            Item("song2.flac", MediaTabKind.AUDIO),
        )
        assertEquals(listOf(MediaTab.VIDEO, MediaTab.AUDIO, MediaTab.OTHER), groups.map { it.tab })
        assertEquals(listOf("clip.mp4", "movie.m3u8"), groups[0].items.map { it.name })
        assertEquals(listOf("song.mp3", "song2.flac"), groups[1].items.map { it.name })
        assertEquals(listOf("cover.jpg", "notes.pdf"), groups[2].items.map { it.name })
    }

    @Test
    fun emptyTabsAreOmitted() {
        val groups = group(Item("a.mp3", MediaTabKind.AUDIO), Item("b.mp3", MediaTabKind.AUDIO))
        assertEquals(listOf(MediaTab.AUDIO), groups.map { it.tab })
        assertEquals(emptyList<MediaTabGroup<Item>>(), group())
    }

    @Test
    fun defaultTabPrefersVideoThenAudio() {
        assertEquals(
            MediaTab.VIDEO,
            defaultMediaTab(group(Item("v.mp4", MediaTabKind.VIDEO), Item("a.mp3", MediaTabKind.AUDIO))),
        )
        // Audio-only pages open on Audio.
        assertEquals(
            MediaTab.AUDIO,
            defaultMediaTab(group(Item("a.mp3", MediaTabKind.AUDIO), Item("i.jpg", MediaTabKind.IMAGE))),
        )
        // Other-only pages open on Other.
        assertEquals(MediaTab.OTHER, defaultMediaTab(group(Item("i.jpg", MediaTabKind.IMAGE))))
        assertNull(defaultMediaTab(emptyList<MediaTabGroup<Item>>()))
    }

    @Test
    fun staleSelectionFallsBackToDefault() {
        val groups = group(Item("a.mp3", MediaTabKind.AUDIO))
        // The Video tab was selected, then its items disappeared.
        assertEquals(MediaTab.AUDIO, mediaGroupFor(groups, MediaTab.VIDEO)?.tab)
        assertEquals(MediaTab.AUDIO, mediaGroupFor(groups, null)?.tab)
        assertEquals(MediaTab.AUDIO, mediaGroupFor(groups, MediaTab.AUDIO)?.tab)
        assertNull(mediaGroupFor(emptyList<MediaTabGroup<Item>>(), MediaTab.AUDIO))
    }
}
