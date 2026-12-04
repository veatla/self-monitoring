package com.dadada.self_monitoring

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifications {
  private const val CHANNEL_REPORT = "report"
  private const val ID_REMINDER = 1
  private const val ID_FAILURE = 2

  /** The sound of a channel cannot change after creation, so each sound gets its own channel. */
  private const val CHANNEL_PREFIX = "reminders_"
  private val SOUNDS = mapOf(
    "notification" to "Напоминания (звук уведомления)",
    "ringtone" to "Напоминания (рингтон)",
    "alarm" to "Напоминания (будильник)",
    "silent" to "Напоминания (без звука)",
  )

  private fun soundUri(sound: String): Uri? = when (sound) {
    "ringtone" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
    "alarm" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    "silent" -> null
    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
  }

  fun ensureChannels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    // The old single channel could have an unwanted sound that the user cannot reset.
    manager.deleteNotificationChannel("reminders")
    for ((sound, title) in SOUNDS) {
      val channel = NotificationChannel(CHANNEL_PREFIX + sound, title, NotificationManager.IMPORTANCE_DEFAULT)
      val uri = soundUri(sound)
      val usage = if (sound == "alarm") AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
      channel.setSound(uri, AudioAttributes.Builder().setUsage(usage).build())
      manager.createNotificationChannel(channel)
    }
    manager.createNotificationChannel(
      NotificationChannel(CHANNEL_REPORT, "Отчёт за день", NotificationManager.IMPORTANCE_DEFAULT)
    )
  }

  private fun reminderChannel(context: Context): String {
    val sound = NativeBridge.reminderSound(NativeBridge.dataDir(context))
    return CHANNEL_PREFIX + if (sound in SOUNDS) sound else "notification"
  }

  private fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(
      context,
      0,
      Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

  private fun action(context: Context, action: String, code: Int): PendingIntent =
    PendingIntent.getBroadcast(
      context,
      code,
      Intent(context, ActionReceiver::class.java).setAction(action),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

  private fun notify(context: Context, id: Int, notification: android.app.Notification) {
    try {
      NotificationManagerCompat.from(context).notify(id, notification)
    } catch (_: SecurityException) {
      // POST_NOTIFICATIONS was not granted; nothing else we can do.
    }
  }

  fun showReminder(context: Context) {
    val pending = NativeBridge.pendingSummary(NativeBridge.dataDir(context))
    val notification = NotificationCompat.Builder(context, reminderChannel(context))
      .setSmallIcon(android.R.drawable.ic_popup_reminder)
      .setContentTitle("Время размяться")
      .setContentText(if (pending.isEmpty()) "Отметь тренировку" else pending)
      .setContentIntent(openApp(context))
      .setAutoCancel(true)
      .addAction(0, "Сделал", action(context, ActionReceiver.ACTION_DONE, 1))
      .addAction(0, "Пропустить", action(context, ActionReceiver.ACTION_SKIP, 2))
      .build()
    notify(context, ID_REMINDER, notification)
  }

  fun cancelReminder(context: Context) {
    NotificationManagerCompat.from(context).cancel(ID_REMINDER)
  }

  fun showFailure(context: Context, reason: String) {
    val notification = NotificationCompat.Builder(context, CHANNEL_REPORT)
      .setSmallIcon(android.R.drawable.stat_notify_error)
      .setContentTitle("Не удалось отправить отчёт за день")
      .setContentText(reason)
      .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
      .setContentIntent(openApp(context))
      .setAutoCancel(true)
      .addAction(0, "Повторить", action(context, ActionReceiver.ACTION_RETRY, 3))
      .build()
    notify(context, ID_FAILURE, notification)
  }

  fun cancelFailure(context: Context) {
    NotificationManagerCompat.from(context).cancel(ID_FAILURE)
  }
}
