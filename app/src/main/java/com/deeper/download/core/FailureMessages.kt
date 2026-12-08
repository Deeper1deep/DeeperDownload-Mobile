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
    REDIRECT_BLOCKED,
    UNKNOWN,
    /** `http:401`: the server wants the user signed in. Distinct from "link expired": a fresh link will not help. */
    SIGN_IN_REQUIRED,
    /** `http:403`: the server refused the request. The link may be fine; the cause is usually a missing Referer/cookie or an expired token — see the diagnostic metadata. */
    HTTP_REFUSED,
    /** A TLS/SSL failure (`tls` code), not a generic network failure. */
    TLS_ERROR,
    /** The host could not be resolved (`dns` code). */
    DNS_ERROR,
    /** The server stopped answering in time (`timeout` code). */
    TIMEOUT_ERROR,
    /** Merging a paired video+audio download failed (`merge` code): the tracks could not be combined into one file. */
    MERGE_FAILED,
    /** The stored quality is no longer offered (`quality_gone` code): a fresh extraction has no matching quality key. */
    QUALITY_GONE,
}

/**
 * A [FailureMessage] plus the HTTP code when there is one (for the generic HTTP sentence).
 * [thirdPartyCookiesBlocked] is true when the failure is a 403/401 recorded while third-party
 * cookie blocking was on (D18): the UI appends the hint that the setting may be the cause.
 * It is diagnostic metadata only — the message itself is unchanged.
 */
data class FailureInfo(val message: FailureMessage, val httpCode: Int = 0, val thirdPartyCookiesBlocked: Boolean = false)

/**
 * Maps a download's machine-readable error code (see `DownloadItem`) to
 * the message the UI should show:
 *
 * - `network` → NO_NETWORK
 * - `storage` → STORAGE_FULL
 * - `http:401` → SIGN_IN_REQUIRED (the server wants a signed-in session)
 * - `http:403` → HTTP_REFUSED (the server refused; not "link expired")
 * - `http:410` → LINK_EXPIRED (the link is gone for good — the actionable
 *   advice is a fresh link)
 * - `http:404` → NOT_FOUND
 * - `http:429` → RATE_LIMITED (the engine already retried with backoff)
 * - `http:5xx` → SERVER_ERROR with the code (retried too before giving up)
 * - other `http:N` → HTTP_ERROR with the code
 * - `stream` → STREAM_ERROR
 * - `tls` → TLS_ERROR, `dns` → DNS_ERROR, `timeout` → TIMEOUT_ERROR
 * - `merge` → MERGE_FAILED, `quality_gone` → QUALITY_GONE
 * - `redirect` → REDIRECT_BLOCKED (the server sent the app somewhere unsafe)
 * - anything else (including null and `incomplete`) → UNKNOWN
 *
 * [wifiOnlyBlocked] wins over every code: when the Wi-Fi-only setting is
 * what stopped the download, that is the message, whatever the engine
 * recorded. (The setting is stored today; the engine wiring that will
 * pass this flag is the reviewer's follow-up.)
 */
fun failureInfoFor(
    errorCode: String?,
    wifiOnlyBlocked: Boolean = false,
    thirdPartyCookiesBlocked: Boolean = false,
): FailureInfo {
    if (wifiOnlyBlocked) return FailureInfo(FailureMessage.WIFI_ONLY_BLOCKED)
    return when {
        errorCode == null -> FailureInfo(FailureMessage.UNKNOWN)
        errorCode == "network" -> FailureInfo(FailureMessage.NO_NETWORK)
        errorCode == "storage" -> FailureInfo(FailureMessage.STORAGE_FULL)
        errorCode == "stream" -> FailureInfo(FailureMessage.STREAM_ERROR)
        errorCode == "tls" -> FailureInfo(FailureMessage.TLS_ERROR)
        errorCode == "dns" -> FailureInfo(FailureMessage.DNS_ERROR)
        errorCode == "timeout" -> FailureInfo(FailureMessage.TIMEOUT_ERROR)
        errorCode == "merge" -> FailureInfo(FailureMessage.MERGE_FAILED)
        errorCode == "quality_gone" -> FailureInfo(FailureMessage.QUALITY_GONE)
        errorCode == "redirect" -> FailureInfo(FailureMessage.REDIRECT_BLOCKED)
        errorCode.startsWith("http:") -> {
            val code = errorCode.removePrefix("http:").toIntOrNull() ?: 0
            // D18: a 403/401 while third-party cookies are blocked carries the hint flag; the
            // setting itself is never changed here.
            val cookieHint = thirdPartyCookiesBlocked && (code == 401 || code == 403)
            when (code) {
                401 -> FailureInfo(FailureMessage.SIGN_IN_REQUIRED, code, cookieHint)
                403 -> FailureInfo(FailureMessage.HTTP_REFUSED, code, cookieHint)
                410 -> FailureInfo(FailureMessage.LINK_EXPIRED, code)
                404 -> FailureInfo(FailureMessage.NOT_FOUND, code)
                429 -> FailureInfo(FailureMessage.RATE_LIMITED, code)
                in 500..599 -> FailureInfo(FailureMessage.SERVER_ERROR, code)
                else -> FailureInfo(FailureMessage.HTTP_ERROR, code)
            }
        }
        else -> FailureInfo(FailureMessage.UNKNOWN)
    }
}
