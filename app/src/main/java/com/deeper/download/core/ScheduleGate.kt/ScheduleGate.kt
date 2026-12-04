package com.deeper.download.core

/** What the global schedule says about starting queued downloads right now. */
sealed interface ScheduleVerdict {
    /** Downloads may start. */
    data object Run : ScheduleVerdict

    /** Outside the window: re-check at [at] (epoch ms), or never (null) when the schedule allows no days. */
    data class WaitForClock(val at: Long?) : ScheduleVerdict

    /** Inside the window, but the Wi-Fi-only setting is on and the network is not unmetered Wi-Fi. */
    data object WaitForWifi : ScheduleVerdict
}

/**
 * The engine's start decision for the global [schedule] (null = no schedule, always run).
 * [wifiOnly] is the app-wide Wi-Fi-only setting and replaces the schedule's own flag;
 * [onWifi] means unmetered Wi-Fi.
 */
fun evaluateSchedule(
    schedule: DownloadSchedule?,
    wifiOnly: Boolean,
    epochMs: Long,
    utcOffsetMinutes: Int,
    onWifi: Boolean,
): ScheduleVerdict {
    if (schedule == null) return ScheduleVerdict.Run
    val gate = schedule.copy(wifiOnly = wifiOnly)
    return when {
        shouldRun(gate, epochMs, utcOffsetMinutes, onWifi) -> ScheduleVerdict.Run
        isInScheduleWindow(gate, epochMs, utcOffsetMinutes) -> ScheduleVerdict.WaitForWifi
        else -> ScheduleVerdict.WaitForClock(nextStart(gate, epochMs, utcOffsetMinutes))
    }
}

/** Stores a set of days as bits (Monday = bit 0), for the settings file. */
fun scheduleDaysToMask(days: Set<ScheduleDay>): Int = days.fold(0) { mask, day -> mask or (1 shl day.ordinal) }

/** The inverse of [scheduleDaysToMask]; bits beyond Sunday are ignored. */
fun scheduleDaysFromMask(mask: Int): Set<ScheduleDay> = ScheduleDay.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
