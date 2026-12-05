package com.deeper.download.core

/** HTTP status codes that mean "this link is dead, get a fresh one". */
private val EXPIRED_LINK_STATUSES = setOf(403, 410)

/**
 * Pure decision for the expired-link refresh flow in
 * `docs/SPEC_batch_and_link_refresh.md`: should this download's link be refreshed
 * (re-detected from its original page) instead of retried as-is? No Android classes —
 * the caller supplies the facts, e.g. the status parsed out of a `DownloadItem`'s
 * stored `errorCode` ("http:403") and any expiry the link is known to carry.
 *
 * Returns true when **either** signal says the link is dead:
 * - [httpStatus] is 403 or 410 — exactly the two codes the spec in
 *   `docs/SPEC_batch_and_link_refresh.md` shows the Refresh action for: the server
 *   refused the link, or the file is gone; retrying the same URL cannot help.
 *   (404 is deliberately not included: the spec does not offer Refresh for it.)
 * - [expiresAtMs] is known and has been reached or passed (`expiresAtMs <= now`) —
 *   a signed link past its expiry is dead even if nothing has probed it since.
 *
 * Everything else returns false: success and redirect statuses (2xx/3xx), other
 * errors (401, 404, 429, 5xx — those are auth, a missing file, throttling or server trouble, not an
 * expired link, and refreshing would not fix them), and unknown values
 * (null status, null expiry, or both).
 *
 * All times are epoch milliseconds.
 */
fun shouldRefreshLink(httpStatus: Int?, expiresAtMs: Long?, now: Long): Boolean {
    if (httpStatus != null && httpStatus in EXPIRED_LINK_STATUSES) return true
    if (expiresAtMs != null && expiresAtMs <= now) return true
    return false
}
