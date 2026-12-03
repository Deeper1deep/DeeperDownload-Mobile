package com.deeper.download.core

/**
 * Pure scheduling decision for one scheduled download, from
 * `docs/SPEC_scheduling_and_import.md`. No Android classes: the caller (a WorkManager
 * worker, per the spec) supplies the facts and acts on the answer.
 *
 * Returns the epoch-millisecond instant at which the download may start:
 * - If the scheduled time is still ahead, that time — [scheduledAt].
 * - If the scheduled time has been reached (or passed, e.g. the phone was off),
 *   right now — [now].
 *
 * Returns `null` when the download is Wi-Fi only ([wifiOnly]) and the current network
 * is not Wi-Fi ([isWifi] is false): no start instant can be promised, because nobody
 * knows when Wi-Fi will come back. The caller should simply ask again when the
 * network changes. This applies whether the scheduled time is past or future.
 *
 * All times are epoch milliseconds, the same form `DownloadItem.scheduledAt` will
 * store, so time zones never enter the calculation.
 */
fun nextRunTime(now: Long, scheduledAt: Long, wifiOnly: Boolean, isWifi: Boolean): Long? {
    if (wifiOnly && !isWifi) return null
    return if (scheduledAt > now) scheduledAt else now
}
