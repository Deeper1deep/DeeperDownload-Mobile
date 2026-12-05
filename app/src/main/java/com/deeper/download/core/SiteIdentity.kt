package com.deeper.download.core

/** What the address bar may honestly say about the connection. It describes transport only, never whether a site is trustworthy. */
enum class SiteSecurity { NONE, ENCRYPTED, NOT_ENCRYPTED, CERTIFICATE_ERROR }

fun siteSecurity(url: String, certificateError: Boolean): SiteSecurity = when {
    certificateError -> SiteSecurity.CERTIFICATE_ERROR
    url.startsWith("https://", ignoreCase = true) -> SiteSecurity.ENCRYPTED
    url.startsWith("http://", ignoreCase = true) -> SiteSecurity.NOT_ENCRYPTED
    else -> SiteSecurity.NONE
}

/** The lower-case host of a web address without a leading "www.", or null when there is none. */
fun siteHost(url: String): String? {
    val rest = url.substringAfter("://", missingDelimiterValue = "")
    val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }.substringAfterLast('@')
    val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
    return host.lowercase().removePrefix("www.").takeIf { it.isNotEmpty() && it != "]" }
}

/** The letter shown when a site has no icon. */
fun siteLetter(title: String, url: String): String {
    val source = siteHost(url)?.removePrefix("m.") ?: title
    val c = source.firstOrNull { it.isLetterOrDigit() } ?: title.firstOrNull { it.isLetterOrDigit() }
    return c?.uppercaseChar()?.toString() ?: "?"
}
