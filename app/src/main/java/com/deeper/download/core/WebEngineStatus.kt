package com.deeper.download.core

/** How well the device's WebView provider fits what the browser wants to use. */
enum class WebEngineStatus {
    /** No WebView provider is installed or enabled. */
    UNAVAILABLE,

    /** A provider is present but some modern features the browser uses are missing. */
    LIMITED,

    /** A provider is present and every feature the browser uses is available. */
    FULL,
}

private val CHROME_TOKEN = Regex("""Chrome/(\d+)""")

/**
 * The Chromium major version announced in a WebView user agent, or null when the agent does not carry a
 * recognisable `Chrome/<n>` token. Only what the runtime reports is used; nothing is guessed.
 */
fun chromiumMajorOf(userAgent: String?): Int? =
    userAgent?.let { CHROME_TOKEN.find(it)?.groupValues?.get(1)?.toIntOrNull() }

/**
 * Overall status from what was detected. [requiredFeaturesMissing] lists the features the browser relies on
 * for its privacy and stability promises (profiles, renderer monitoring); it is empty when all are present.
 */
fun classifyWebEngine(providerPresent: Boolean, requiredFeaturesMissing: List<String>): WebEngineStatus = when {
    !providerPresent -> WebEngineStatus.UNAVAILABLE
    requiredFeaturesMissing.isNotEmpty() -> WebEngineStatus.LIMITED
    else -> WebEngineStatus.FULL
}
