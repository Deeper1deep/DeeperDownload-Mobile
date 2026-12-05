package com.deeper.download.core

/**
 * Turns a raw "online / offline" signal into one that does not flap. Going online is reported at
 * once; going offline is reported only if the network stays gone for [graceMs]. A Wi-Fi to mobile
 * handover (offline for a moment, then online) therefore never reaches the downloads as a failure.
 *
 * [schedule] runs a block after a delay and returns a function that cancels it; [publish] receives
 * the settled value. Everything runs on one thread (the main thread in the app).
 */
class OfflineDebounce(
    private val graceMs: Long,
    private val schedule: (Long, () -> Unit) -> (() -> Unit),
    private val publish: (Boolean) -> Unit,
    initial: Boolean,
) {
    private var published = initial
    private var cancelPending: (() -> Unit)? = null

    fun onRaw(online: Boolean) {
        if (online) {
            cancelPending?.invoke()
            cancelPending = null
            if (!published) {
                published = true
                publish(true)
            }
            return
        }
        if (!published || cancelPending != null) return
        cancelPending = schedule(graceMs) {
            cancelPending = null
            published = false
            publish(false)
        }
    }
}
