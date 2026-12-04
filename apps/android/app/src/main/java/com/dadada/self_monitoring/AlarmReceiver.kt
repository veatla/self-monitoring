package com.dadada.self_monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/** Fires at reminder times, at the report time and at midnight, then schedules the next day. */
class AlarmReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val pending = goAsync()
    thread {
      try {
        Notifications.ensureChannels(context)
        when (intent.action) {
          ACTION_REMINDER -> {
            ExerciseReminder.refresh(context, alert = true)
            // Learn whether the day was finished on another device; that removes the notification.
            ReportWorker.enqueue(context, quiet = true)
          }
          ACTION_REPORT -> ReportWorker.enqueue(context, quiet = false)
          // Yesterday's reminder goes away; today's appears at the first reminder time.
          ACTION_NEW_DAY -> ExerciseReminder.refresh(context)
        }
        Scheduler.scheduleAll(context)
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION_REMINDER = "com.dadada.self_monitoring.REMINDER"
    const val ACTION_REPORT = "com.dadada.self_monitoring.REPORT"
    const val ACTION_NEW_DAY = "com.dadada.self_monitoring.NEW_DAY"
  }
}
