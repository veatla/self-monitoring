package com.dadada.self_monitoring

import android.content.Context
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.isOpen
import java.time.LocalTime

/** "HH:MM" parsed, or null if malformed. */
fun parseTime(text: String): LocalTime? {
  val match = Regex("""(\d{1,2}):(\d{1,2})""").matchEntire(text.trim()) ?: return null
  val (h, m) = match.destructured
  return if (h.toInt() in 0..23 && m.toInt() in 0..59) LocalTime.of(h.toInt(), m.toInt()) else null
}

/**
 * Whether the "do your exercises" notification must be on screen: from the first
 * reminder time of the day until the day is done (or skipped in the app).
 */
fun reminderDue(record: DayRecord, reminderTimes: List<String>, now: LocalTime): Boolean {
  val first = reminderTimes.mapNotNull(::parseTime).minOrNull() ?: return false
  return isOpen(record.status) && record.tasks.isNotEmpty() && now >= first
}

object ExerciseReminder {
  /**
   * Shows, updates or removes the notification according to the stored data.
   * `alert` plays the sound again (a reminder time); otherwise the change is silent.
   */
  @Synchronized
  fun refresh(context: Context, alert: Boolean = false) {
    val settings = context.app.settings.load()
    val record = context.app.days.todayRecord()
    if (reminderDue(record, settings.reminderTimes, LocalTime.now())) {
      val pending = record.tasks.filterNot { it.done }.joinToString(", ") { "${it.title}: ${it.count}" }
      Notifications.showReminder(context, record.date, pending, settings.reminderSound, alert)
    } else {
      Notifications.cancelReminder(context)
    }
  }
}
