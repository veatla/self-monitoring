package com.dadada.self_monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/** Alarms and notifications do not survive a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val pending = goAsync()
    thread {
      try {
        Notifications.ensureChannels(context)
        Scheduler.scheduleAll(context)
        ExerciseReminder.refresh(context)
        EyeRestService.apply(context)
      } finally {
        pending.finish()
      }
    }
  }
}
