package com.deeper.download.core

/** The brand a quick link belongs to; the UI maps it to tile colors and a glyph. */
enum class QuickLinkBrand { YOUTUBE, TIKTOK, INSTAGRAM, FACEBOOK }

/**
 * One tile on the browser's start page. The list is data-driven on
 * purpose: adding a site later is one more entry here, no UI change.
 * Names are brand names — the same in every language.
 */
data class QuickLink(val id: String, val name: String, val url: String, val brand: QuickLinkBrand)

/** The start page's quick links, in display order. */
val QUICK_LINKS: List<QuickLink> = listOf(
    QuickLink("youtube", "YouTube", "https://m.youtube.com", QuickLinkBrand.YOUTUBE),
    QuickLink("tiktok", "TikTok", "https://www.tiktok.com", QuickLinkBrand.TIKTOK),
    QuickLink("instagram", "Instagram", "https://www.instagram.com", QuickLinkBrand.INSTAGRAM),
    QuickLink("facebook", "Facebook", "https://m.facebook.com", QuickLinkBrand.FACEBOOK),
)
