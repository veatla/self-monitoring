package com.dadada.self_monitoring.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The only sync server the app talks to. */
const val SERVER_URL = "https://vod.gand.one"

data class Task(val id: String, val title: String, val count: Int)

data class Settings(
  val tasks: List<Task> = listOf(Task("squats", "Приседания", 15), Task("pushups", "Отжимания", 10)),
  val reminderTimes: List<String> = listOf("10:00", "18:00"),
  val reportTime: String = "22:00",
  /** "notification", "ringtone", "alarm" or "silent". */
  val reminderSound: String = "notification",
  val stepsGoal: Int = 10_000,
  val eyesBreakEnabled: Boolean = true,
  val breakIntervalMin: Int = 20,
  val breakDurationSec: Int = 20,
  val syncUsername: String = "",
  val syncToken: String = "",
) {
  val loggedIn get() = syncToken.isNotEmpty()
}

/** `settings.json`, in the format the previous version of the app wrote. */
class SettingsStore(private val file: File) {
  @Synchronized
  fun load(): Settings {
    val o = read()
    val d = Settings()
    return Settings(
      tasks = o.optJSONArray("tasks")?.objects()?.map { Task(it.getString("id"), it.getString("title"), it.getInt("count")) }
        ?: d.tasks,
      reminderTimes = o.optJSONArray("reminder_times")?.let { a -> (0 until a.length()).map { a.getString(it) } }
        ?: d.reminderTimes,
      reportTime = o.optString("report_time", d.reportTime),
      reminderSound = o.optString("reminder_sound", d.reminderSound),
      stepsGoal = o.optInt("steps_goal", d.stepsGoal),
      eyesBreakEnabled = o.optBoolean("eyes_break_enabled", d.eyesBreakEnabled),
      breakIntervalMin = o.optInt("break_interval_min", d.breakIntervalMin),
      breakDurationSec = o.optInt("break_duration_sec", d.breakDurationSec),
      syncUsername = o.optString("sync_username", ""),
      syncToken = o.optString("sync_token", ""),
    )
  }

  @Synchronized
  fun update(change: (Settings) -> Settings): Settings {
    val s = change(load())
    val tasks = JSONArray()
    s.tasks.forEach { tasks.put(JSONObject().put("id", it.id).put("title", it.title).put("count", it.count)) }
    // Keys this app does not know about are kept.
    val o = read()
      .put("tasks", tasks)
      .put("reminder_times", JSONArray(s.reminderTimes))
      .put("report_time", s.reportTime)
      .put("reminder_sound", s.reminderSound)
      .put("steps_goal", s.stepsGoal)
      .put("eyes_break_enabled", s.eyesBreakEnabled)
      .put("break_interval_min", s.breakIntervalMin)
      .put("break_duration_sec", s.breakDurationSec)
      .put("sync_username", s.syncUsername)
      .put("sync_token", s.syncToken)
    file.parentFile?.mkdirs()
    // Write aside and rename, so an interrupted write cannot destroy the settings.
    val temp = File(file.path + ".tmp")
    temp.writeText(o.toString(2))
    if (!temp.renameTo(file)) {
      file.writeText(temp.readText())
      temp.delete()
    }
    return s
  }

  private fun read(): JSONObject = try {
    JSONObject(file.readText())
  } catch (_: Exception) {
    JSONObject()
  }
}
