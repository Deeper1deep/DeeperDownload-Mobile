package com.deeper.download.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.deeper.download.deeperApp

/**
 * The scheduler's single wake-up: an inexact alarm (it may run a little late, never early) that
 * lets the engine re-check its schedule when the window opens. The engine re-arms it on every
 * start decision, so it also comes back after a reboot ([BootReceiver]).
 */
class ScheduleAlarm(private val context: Context) {
    private val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /** Arms the wake-up at [atMs] (epoch milliseconds), replacing any earlier one; null cancels it. */
    fun arm(atMs: Long?) {
        runCatching {
            val intent = Intent(context, ScheduleReceiver::class.java).setAction(ACTION_WAKE)
            val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (atMs == null) manager.cancel(pending) else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
        }
    }

    companion object {
        const val ACTION_WAKE = "com.deeper.download.action.SCHEDULE_WAKE"
    }
}

/** Runs when the scheduler's alarm fires: the engine re-checks and starts what the window now allows, or re-arms. */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ScheduleAlarm.ACTION_WAKE) return
        context.deeperApp.engine.recheckSchedule()
    }
}
