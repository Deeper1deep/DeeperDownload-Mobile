package com.deeper.download.core

/**
 * The link to offer a download for when the app opens with [clipboardText] on
 * the clipboard — or null when there is nothing to offer: the clipboard holds
 * no link, or it holds exactly the link that was already offered before
 * ([alreadyOfferedUrl]), so the same link is never offered twice.
 */
fun clipboardOfferLink(clipboardText: String?, alreadyOfferedUrl: String?): String? {
    if (clipboardText.isNullOrBlank()) return null
    val link = extractSharedLink(clipboardText) ?: return null
    return if (link == alreadyOfferedUrl) null else link
}
