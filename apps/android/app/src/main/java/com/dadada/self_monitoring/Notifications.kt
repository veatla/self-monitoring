package com.dadada.self_monitoring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifications {
  private const val CHANNEL_REPORT = "report"
  const val CHANNEL_REST = "eye_rest"
  const val CHANNEL_REST_TIMER = "eye_rest_timer"
  private const val ID_REMINDER = 1
  private const val ID_FAILURE = 2
  const val ID_REST = 3
  const val ID_REST_TIMER = 4
  private const val EXTRA_SHOWN = "shown"

  /** The sound of a channel cannot change after creation, so each sound gets its own channel. */
  private const val CHANNEL_PREFIX = "reminders_"
  val SOUNDS = linkedMapOf(
    "notification" to "Обычное уведомление",
    "ringtone" to "Рингтон",
    "alarm" to "Будильник",
    "silent" to "Без звука",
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
      val channel = NotificationChannel(CHANNEL_PREFIX + sound, "Напоминания: $title", NotificationManager.IMPORTANCE_DEFAULT)
      val usage = if (sound == "alarm") AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
      channel.setSound(soundUri(sound), AudioAttributes.Builder().setUsage(usage).build())
      manager.createNotificationChannel(channel)
    }
    manager.createNotificationChannel(NotificationChannel(CHANNEL_REPORT, "Отчёт за день", NotificationManager.IMPORTANCE_DEFAULT))
    manager.createNotificationChannel(NotificationChannel(CHANNEL_REST, "Отдых для глаз", NotificationManager.IMPORTANCE_HIGH))
    manager.createNotificationChannel(
      NotificationChannel(CHANNEL_REST_TIMER, "Таймер отдыха для глаз", NotificationManager.IMPORTANCE_MIN)
    )
  }

  fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(
      context,
      0,
      Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

  private fun broadcast(context: Context, action: String, code: Int, date: String? = null): PendingIntent =
    PendingIntent.getBroadcast(
      context,
      code,
      Intent(context, ActionReceiver::class.java).setAction(action).putExtra(ActionReceiver.EXTRA_DATE, date),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

  fun post(context: Context, id: Int, notification: Notification) {
    try {
      NotificationManagerCompat.from(context).notify(id, notification)
    } catch (_: SecurityException) {
      // POST_NOTIFICATIONS was not granted; nothing else we can do.
    }
  }

  fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

  /**
   * Stays until the exercises are done. Android 14+ lets the user swipe even an
   * ongoing notification away, so its delete intent puts it straight back.
   */
  fun showReminder(context: Context, date: String, pending: String, sound: String, alert: Boolean) {
    val channel = CHANNEL_PREFIX + if (sound in SOUNDS) sound else "notification"
    val text = pending.ifEmpty { "Отметь тренировку" }
    val shown = Bundle().apply { putString(EXTRA_SHOWN, "$date|$channel|$text") }
    // Posting over a notification that is already there would not ring again.
    if (alert) cancelReminder(context)
    // A silent repost of the same content could cut off the sound still playing.
    else if (isShowing(context, ID_REMINDER, shown.getString(EXTRA_SHOWN))) return
    val notification = NotificationCompat.Builder(context, channel)
      .setSmallIcon(android.R.drawable.ic_popup_reminder)
      .setContentTitle("Время размяться")
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setCategory(NotificationCompat.CATEGORY_REMINDER)
      .setContentIntent(openApp(context))
      .setOngoing(true)
      .setAutoCancel(false)
      .setSilent(!alert)
      .addExtras(shown)
      .setDeleteIntent(broadcast(context, ActionReceiver.ACTION_RESTORE, 4))
      .addAction(0, "Сделал", broadcast(context, ActionReceiver.ACTION_DONE, 1, date))
      .build()
    post(context, ID_REMINDER, notification)
  }

  private fun isShowing(context: Context, id: Int, content: String?): Boolean =
    context.getSystemService(NotificationManager::class.java).activeNotifications
      .any { it.id == id && it.notification.extras.getString(EXTRA_SHOWN) == content }

  fun cancelReminder(context: Context) = cancel(context, ID_REMINDER)

  fun showFailure(context: Context, reason: String) {
    val notification = NotificationCompat.Builder(context, CHANNEL_REPORT)
      .setSmallIcon(android.R.drawable.stat_notify_error)
      .setContentTitle("Не удалось отправить отчёт за день")
      .setContentText(reason)
      .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
      .setContentIntent(openApp(context))
      .setAutoCancel(true)
      .addAction(0, "Повторить", broadcast(context, ActionReceiver.ACTION_RETRY, 3))
      .build()
    post(context, ID_FAILURE, notification)
  }

  fun cancelFailure(context: Context) = cancel(context, ID_FAILURE)
}
