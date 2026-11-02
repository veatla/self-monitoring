package com.dadada.self_monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/** Handles notification buttons: "Сделал", "Пропустить" and "Повторить". */
class ActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val pending = goAsync()
    thread {
      try {
        val dir = NativeBridge.dataDir(context)
        when (intent.action) {
          ACTION_DONE, ACTION_SKIP -> {
            val error = NativeBridge.applyAction(dir, if (intent.action == ACTION_DONE) "done" else "skip")
            if (error.isEmpty()) {
              Notifications.cancelReminder(context)
              ReportWorker.enqueue(context, quiet = true)
            }
          }
          ACTION_RETRY -> ReportWorker.enqueue(context, quiet = false)
        }
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION_DONE = "com.dadada.self_monitoring.ACTION_DONE"
    const val ACTION_SKIP = "com.dadada.self_monitoring.ACTION_SKIP"
    const val ACTION_RETRY = "com.dadada.self_monitoring.ACTION_RETRY"
  }
}
