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
  private const val NEW_DAY_CODE = 300

  /** Next local occurrence of "HH:MM" strictly after `now`, or null if malformed. */
  fun nextTrigger(time: String, now: Calendar = Calendar.getInstance()): Long? {
    val parsed = parseTime(time) ?: return null
    val at = (now.clone() as Calendar).apply {
      set(Calendar.HOUR_OF_DAY, parsed.hour)
      set(Calendar.MINUTE, parsed.minute)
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

  /** Replaces all alarms with the times currently stored in the settings. */
  @Synchronized
  fun scheduleAll(context: Context) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    for (i in 0 until MAX_REMINDERS) alarms.cancel(pending(context, REMINDER_BASE + i, AlarmReceiver.ACTION_REMINDER))
    alarms.cancel(pending(context, REPORT_CODE, AlarmReceiver.ACTION_REPORT))

    fun set(time: String, code: Int, action: String) {
      val at = nextTrigger(time) ?: return
      alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, code, action))
    }

    val settings = context.app.settings.load()
    settings.reminderTimes.take(MAX_REMINDERS).forEachIndexed { i, time ->
      set(time, REMINDER_BASE + i, AlarmReceiver.ACTION_REMINDER)
    }
    set(settings.reportTime, REPORT_CODE, AlarmReceiver.ACTION_REPORT)
    set("00:00", NEW_DAY_CODE, AlarmReceiver.ACTION_NEW_DAY)
  }
}
