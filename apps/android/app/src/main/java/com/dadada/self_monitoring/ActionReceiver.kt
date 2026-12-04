package com.dadada.self_monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dadada.self_monitoring.data.today
import kotlin.concurrent.thread

/** Notification buttons ("Сделал", "Повторить") and the swipe of the exercise reminder. */
class ActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val pending = goAsync()
    thread {
      try {
        when (intent.action) {
          ACTION_DONE -> {
            // A button left over from another day must not complete today.
            if (intent.getStringExtra(EXTRA_DATE) == today() && runCatching { context.app.days.completeAll() }.isSuccess) {
              context.app.dataChanged()
              ReportWorker.enqueue(context, quiet = true)
            } else {
              ExerciseReminder.refresh(context)
            }
          }
          ACTION_RESTORE -> ExerciseReminder.refresh(context)
          ACTION_RETRY -> ReportWorker.enqueue(context, quiet = false)
        }
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION_DONE = "com.dadada.self_monitoring.ACTION_DONE"
    const val ACTION_RESTORE = "com.dadada.self_monitoring.ACTION_RESTORE"
    const val ACTION_RETRY = "com.dadada.self_monitoring.ACTION_RETRY"
    const val EXTRA_DATE = "date"
  }
}
