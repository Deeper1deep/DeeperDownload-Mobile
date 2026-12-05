package com.deeper.download.core

/**
 * Pure rules for tidying the list of detected media, kept apart from Android so they can be tested.
 */
object PlaylistSiblings {
    /** `index-v1-a1.m3u8`, `video_v2.m3u8`, `stream-a1.m3u8`: a quality or audio level of a bigger playlist. */
    private val LEVEL_NAME = Regex("""^index[-_].*|.*_v\d+.*|.*-[av]\d+.*|.*_a\d+.*""", RegexOption.IGNORE_CASE)
    private val MASTER_NAME = Regex("""master|playlist""", RegexOption.IGNORE_CASE)

    /**
     * Playlists to hide without fetching anything: when a folder holds a master-looking playlist
     * (`master.m3u8`, `playlist.m3u8`, or the only one that is not named like a level), the other
     * playlists of that folder are its levels.
     */
    fun hiddenUrls(playlistUrls: Collection<String>): Set<String> {
        val hidden = HashSet<String>()
        val byFolder = playlistUrls.distinct().groupBy { folderOf(it) }
        for ((_, urls) in byFolder) {
            if (urls.size < 2) continue
            val masters = urls.filter { MASTER_NAME.containsMatchIn(nameOf(it)) }
                .ifEmpty {
                    val notLevels = urls.filterNot { LEVEL_NAME.matches(nameOf(it)) }
                    if (notLevels.size == 1 && urls.size - 1 >= 1) notLevels else emptyList()
                }
            if (masters.isEmpty()) continue
            urls.filter { it !in masters }.forEach { hidden += it }
        }
        return hidden
    }

    private fun pathOf(url: String) = url.substringBefore('#').substringBefore('?')
    private fun folderOf(url: String) = pathOf(url).substringBeforeLast('/')
    private fun nameOf(url: String) = pathOf(url).substringAfterLast('/')
}

object ImageSizes {
    /**
     * The same picture is often offered in several sizes: `pic._V1_SX300_.jpg`, `pic.jpg@200w_200h.webp`.
     * Two addresses with the same key are the same picture.
     */
    fun sameImageKey(url: String): String {
        val path = url.substringBefore('#').substringBefore('?')
        val slash = path.lastIndexOf('/')
        val folder = path.substring(0, slash + 1)
        var name = path.substring(slash + 1)
        val v = name.indexOf("._V")
        if (v > 0) name = name.substring(0, v)
        val at = name.indexOf('@')
        if (at > 0) name = name.substring(0, at)
        return (folder + name).lowercase()
    }
}
