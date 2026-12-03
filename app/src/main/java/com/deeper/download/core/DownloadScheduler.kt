package com.deeper.download.core

/** Days of the week, Monday first. (The scheduler does its own epoch math, so it needs no java.time.) */
enum class ScheduleDay { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY }

/**
 * When downloads may run: a daily window that starts at [startMinutesOfDay]
 * (minutes after local midnight, 0–1439) on each of [days].
 *
 * - [endMinutesOfDay] is the window's end on the same day; an end at or
 *   before the start means the window **crosses midnight** into the next
 *   day (22:00–06:00 starts on the listed day and ends the morning after).
 *   An end exactly equal to the start means the window runs the full 24
 *   hours from the start.
 * - A null [endMinutesOfDay] means the window runs from the start until
 *   the end of that day.
 * - The day a window belongs to is the day it **starts**: a Friday
 *   22:00–06:00 window covers Saturday 03:00, but not Saturday 22:00.
 */
data class DownloadSchedule(
    val startMinutesOfDay: Int,
    val endMinutesOfDay: Int? = null,
    val days: Set<ScheduleDay> = ScheduleDay.entries.toSet(),
    val wifiOnly: Boolean = false,
)

private const val DAY_MS = 86_400_000L
private const val MINUTE_MS = 60_000L

/** The local day number (days since the epoch) for [epochMs] in the zone [utcOffsetMinutes] from UTC. */
private fun localDayIndex(epochMs: Long, utcOffsetMinutes: Int): Long =
    Math.floorDiv(epochMs + utcOffsetMinutes * MINUTE_MS, DAY_MS)

/** Day 0 of the epoch (1970-01-01) was a Thursday, index 3 with Monday = 0. */
private fun dayOfWeek(dayIndex: Long): ScheduleDay =
    ScheduleDay.entries[Math.floorMod(dayIndex + 3, 7).toInt()]

private fun windowStartMs(dayIndex: Long, startMinutesOfDay: Int, utcOffsetMinutes: Int): Long =
    dayIndex * DAY_MS + startMinutesOfDay * MINUTE_MS - utcOffsetMinutes * MINUTE_MS

private fun windowLengthMinutes(schedule: DownloadSchedule): Long {
    val end = schedule.endMinutesOfDay ?: return (1440 - schedule.startMinutesOfDay).toLong()
    val length = (end - schedule.startMinutesOfDay + 1440) % 1440
    return if (length == 0) 1440L else length.toLong()
}

/** True when [epochMs] falls inside one of the schedule's windows (ignoring the Wi-Fi flag). */
fun isInScheduleWindow(schedule: DownloadSchedule, epochMs: Long, utcOffsetMinutes: Int): Boolean {
    val today = localDayIndex(epochMs, utcOffsetMinutes)
    // Yesterday is checked too: its window may cross midnight into today.
    for (day in listOf(today, today - 1)) {
        if (dayOfWeek(day) !in schedule.days) continue
        val start = windowStartMs(day, schedule.startMinutesOfDay, utcOffsetMinutes)
        val end = start + windowLengthMinutes(schedule) * MINUTE_MS
        if (epochMs in start until end) return true
    }
    return false
}

/** True when the schedule allows running at [epochMs]: inside a window, and on Wi-Fi when the schedule demands it. */
fun shouldRun(schedule: DownloadSchedule, epochMs: Long, utcOffsetMinutes: Int, onWifi: Boolean): Boolean {
    if (schedule.wifiOnly && !onWifi) return false
    return isInScheduleWindow(schedule, epochMs, utcOffsetMinutes)
}

/**
 * The next moment the schedule's window is open, as epoch milliseconds: the
 * current moment when it is already inside a window, otherwise the start of
 * the next window on an allowed day (at most a week ahead). Null only when
 * the schedule allows no days at all. The Wi-Fi flag is not considered here;
 * it gates [shouldRun], not the clock.
 */
fun nextStart(schedule: DownloadSchedule, epochMs: Long, utcOffsetMinutes: Int): Long? {
    if (schedule.days.isEmpty()) return null
    if (isInScheduleWindow(schedule, epochMs, utcOffsetMinutes)) return epochMs
    val today = localDayIndex(epochMs, utcOffsetMinutes)
    for (delta in 0..7) {
        val day = today + delta
        if (dayOfWeek(day) !in schedule.days) continue
        val start = windowStartMs(day, schedule.startMinutesOfDay, utcOffsetMinutes)
        if (start > epochMs) return start
    }
    return null
}
