package com.deeper.download.browser

/** Address rules for what a web page may hand to other apps or to the download manager. Pure, so they are unit tested. */
object ExternalLinks {
    /** Schemes that read local files or run code; a page never gets to open these outside the WebView. */
    private val BLOCKED = setOf("file", "content", "javascript", "data", "blob", "about", "chrome", "view-source", "ftp-local")

    fun isBlockedScheme(scheme: String?): Boolean = scheme == null || scheme.lowercase() in BLOCKED

    /**
     * A download address must be http or https. Anything else (file, content, javascript, intent ...) is
     * refused before it reaches the download manager. Returns true when [url] may be passed on.
     */
    fun isDownloadAddress(url: String?): Boolean {
        val s = url?.trim()?.lowercase() ?: return false
        return s.startsWith("http://") || s.startsWith("https://")
    }

    /**
     * Whether an `intent:` address may be started. It must not target this app's own package (that would let a
     * page start the app's private screens) and its data, if any, must not be a local-file scheme.
     */
    fun isSafeIntentTarget(targetPackage: String?, dataScheme: String?, ownPackage: String): Boolean {
        if (targetPackage != null && targetPackage == ownPackage) return false
        if (dataScheme != null && isBlockedScheme(dataScheme)) return false
        return true
    }
}
