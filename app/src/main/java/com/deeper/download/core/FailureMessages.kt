package com.deeper.download.core

/** The user-facing reason a download failed; the UI turns each value into a localized sentence. */
enum class FailureMessage {
    NO_NETWORK,
    STORAGE_FULL,
    LINK_EXPIRED,
    WIFI_ONLY_BLOCKED,
    NOT_FOUND,
    RATE_LIMITED,
    SERVER_ERROR,
    HTTP_ERROR,
    STREAM_ERROR,
    UNKNOWN,
}

/** A [FailureMessage] plus the HTTP code when there is one (for the generic HTTP sentence). */
data class FailureInfo(val message: FailureMessage, val httpCode: Int = 0)

/**
 * Maps a download's machine-readable error code (see `DownloadItem`) to
 * the message the UI should show:
 *
 * - `network` → NO_NETWORK
 * - `storage` → STORAGE_FULL
 * - `http:403` / `http:410` → LINK_EXPIRED (the server refuses or the
 *   link is gone for good — the actionable advice is a fresh link)
 * - `http:404` → NOT_FOUND
 * - `http:429` → RATE_LIMITED (the engine already retried with backoff)
 * - `http:5xx` → SERVER_ERROR with the code (retried too before giving up)
 * - other `http:N` → HTTP_ERROR with the code
 * - `stream` → STREAM_ERROR
 * - anything else (including null and `incomplete`) → UNKNOWN
 *
 * [wifiOnlyBlocked] wins over every code: when the Wi-Fi-only setting is
 * what stopped the download, that is the message, whatever the engine
 * recorded. (The setting is stored today; the engine wiring that will
 * pass this flag is the reviewer's follow-up.)
 */
fun failureInfoFor(errorCode: String?, wifiOnlyBlocked: Boolean = false): FailureInfo {
    if (wifiOnlyBlocked) return FailureInfo(FailureMessage.WIFI_ONLY_BLOCKED)
    return when {
        errorCode == null -> FailureInfo(FailureMessage.UNKNOWN)
        errorCode == "network" -> FailureInfo(FailureMessage.NO_NETWORK)
        errorCode == "storage" -> FailureInfo(FailureMessage.STORAGE_FULL)
        errorCode == "stream" -> FailureInfo(FailureMessage.STREAM_ERROR)
        errorCode.startsWith("http:") -> {
            val code = errorCode.removePrefix("http:").toIntOrNull() ?: 0
            when (code) {
                403, 410 -> FailureInfo(FailureMessage.LINK_EXPIRED, code)
                404 -> FailureInfo(FailureMessage.NOT_FOUND, code)
                429 -> FailureInfo(FailureMessage.RATE_LIMITED, code)
                in 500..599 -> FailureInfo(FailureMessage.SERVER_ERROR, code)
                else -> FailureInfo(FailureMessage.HTTP_ERROR, code)
            }
        }
        else -> FailureInfo(FailureMessage.UNKNOWN)
    }
}
