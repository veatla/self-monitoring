package com.dadada.self_monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fires at reminder times and at the report time, then schedules the next day. */
class AlarmReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    Notifications.ensureChannels(context)
    when (intent.action) {
      ACTION_REMINDER ->
        if (NativeBridge.isDayOpen(NativeBridge.dataDir(context))) Notifications.showReminder(context)
      ACTION_REPORT -> ReportWorker.enqueue(context, quiet = false)
    }
    Scheduler.scheduleAll(context)
  }

  companion object {
    const val ACTION_REMINDER = "com.dadada.self_monitoring.REMINDER"
    const val ACTION_REPORT = "com.dadada.self_monitoring.REPORT"
  }
}
