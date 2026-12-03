package com.deeper.download.core

/**
 * The media sheet's tabs: detected media split into Video, Audio and
 * Other. Pure logic — the UI maps its media kinds onto [MediaTabKind]
 * (the same mirror pattern as [QualityOption]) and renders the groups
 * returned here.
 */
enum class MediaTab { VIDEO, AUDIO, OTHER }

/** A detected item's kind, mirrored in core so grouping stays testable. */
enum class MediaTabKind { VIDEO, AUDIO, IMAGE, STREAM, FILE }

/** Streams are video (their variants are the quality picker), images and files are "other". */
fun mediaTabFor(kind: MediaTabKind): MediaTab = when (kind) {
    MediaTabKind.VIDEO, MediaTabKind.STREAM -> MediaTab.VIDEO
    MediaTabKind.AUDIO -> MediaTab.AUDIO
    MediaTabKind.IMAGE, MediaTabKind.FILE -> MediaTab.OTHER
}

/** One visible tab and its items, in the order they were detected. */
data class MediaTabGroup<T>(val tab: MediaTab, val items: List<T>)

/**
 * Groups [items] by tab. Tabs come back in Video, Audio, Other order,
 * items keep their detection order inside a tab, and tabs with no
 * items are omitted (the UI hides them).
 */
fun <T> groupMediaByTab(items: List<T>, kindOf: (T) -> MediaTabKind): List<MediaTabGroup<T>> {
    val byTab = items.groupBy { mediaTabFor(kindOf(it)) }
    return MediaTab.entries.mapNotNull { tab -> byTab[tab]?.let { MediaTabGroup(tab, it) } }
}

/**
 * The tab to show first: Video when anything video-like was found,
 * else Audio (an audio-only page opens on its music), else the first
 * visible tab. Null when there are no groups at all.
 */
fun defaultMediaTab(groups: List<MediaTabGroup<*>>): MediaTab? =
    groups.firstOrNull { it.tab == MediaTab.VIDEO }?.tab
        ?: groups.firstOrNull { it.tab == MediaTab.AUDIO }?.tab
        ?: groups.firstOrNull()?.tab

/** The group for [tab], or the default group when [tab] is not among [groups] (stale selection). */
fun <T> mediaGroupFor(groups: List<MediaTabGroup<T>>, tab: MediaTab?): MediaTabGroup<T>? {
    if (tab != null) groups.firstOrNull { it.tab == tab }?.let { return it }
    val fallback = defaultMediaTab(groups) ?: return null
    return groups.firstOrNull { it.tab == fallback }
}
