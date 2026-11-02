package com.dadada.self_monitoring

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

/** Schedules the daily reminders and the end-of-day report with AlarmManager. */
object Scheduler {
  private const val REMINDER_BASE = 100
  private const val MAX_REMINDERS = 10
  private const val REPORT_CODE = 200

  /** Next local occurrence of "HH:MM" strictly after `now`, or null if malformed. */
  fun nextTrigger(time: String, now: Calendar = Calendar.getInstance()): Long? {
    val parts = time.trim().split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
    if (parts.size != 2 || hour !in 0..23 || minute !in 0..59) return null
    val at = (now.clone() as Calendar).apply {
      set(Calendar.HOUR_OF_DAY, hour)
      set(Calendar.MINUTE, minute)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }
    if (!at.after(now)) at.add(Calendar.DAY_OF_YEAR, 1)
    return at.timeInMillis
  }

  private fun pending(context: Context, code: Int, action: String): PendingIntent =
    PendingIntent.getBroadcast(
      context,
      code,
      Intent(context, AlarmReceiver::class.java).setAction(action),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

  /** Replaces all alarms with the times currently stored in settings.json. */
  fun scheduleAll(context: Context) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    for (i in 0 until MAX_REMINDERS) alarms.cancel(pending(context, REMINDER_BASE + i, AlarmReceiver.ACTION_REMINDER))
    alarms.cancel(pending(context, REPORT_CODE, AlarmReceiver.ACTION_REPORT))

    val (reminders, report) = NativeBridge.schedule(NativeBridge.dataDir(context)).split(";").let {
      (it.getOrElse(0) { "" }) to (it.getOrElse(1) { "" })
    }
    reminders.split(",").filter { it.isNotBlank() }.take(MAX_REMINDERS).forEachIndexed { i, time ->
      val at = nextTrigger(time) ?: return@forEachIndexed
      alarms.setAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP, at, pending(context, REMINDER_BASE + i, AlarmReceiver.ACTION_REMINDER)
      )
    }
    nextTrigger(report)?.let {
      alarms.setAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP, it, pending(context, REPORT_CODE, AlarmReceiver.ACTION_REPORT)
      )
    }
  }
}
