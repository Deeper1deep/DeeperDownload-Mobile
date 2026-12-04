package com.deeper.download.core

/** A desktop Chrome user agent, used when there is no mobile one to transform. */
const val FALLBACK_DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

private val ANDROID_SEGMENT = Regex("""\(Linux; Android [^)]*\)""")
private val MOBILE_TOKEN = Regex(""" ?Mobile(?=[\s;)]|$)""")

/**
 * The desktop version of the browser's mobile user agent: the Android
 * device segment becomes a desktop Linux one and the `Mobile` token goes
 * away, while the browser's own version tokens are kept — sites that gate
 * on the Chrome version keep working, and sites that gate on "mobile" now
 * serve their desktop page. The agent is derived from the *live* UA the
 * caller passes in (the WebView's current `userAgentString` at toggle
 * time), so it tracks WebView updates instead of a fixed string. An
 * agent that is already a desktop one is returned unchanged (minus the
 * `Mobile` token, if present); a missing or unrecognisable agent falls
 * back to a plain desktop Chrome agent.
 */
fun desktopUserAgent(mobileUserAgent: String?): String {
    if (mobileUserAgent.isNullOrBlank()) return FALLBACK_DESKTOP_USER_AGENT
    val withoutMobile = MOBILE_TOKEN.replace(mobileUserAgent, "")
    val isDesktop = withoutMobile.contains("(X11; Linux x86_64)")
    if (!isDesktop && !ANDROID_SEGMENT.containsMatchIn(withoutMobile)) return FALLBACK_DESKTOP_USER_AGENT
    return withoutMobile.replace(ANDROID_SEGMENT, "(X11; Linux x86_64)")
}
