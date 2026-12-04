package com.dadada.self_monitoring.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

const val PENDING = "pending"
const val DONE = "done"
const val SKIPPED = "skipped"

data class DayTask(
  val id: String,
  val title: String,
  val count: Int,
  val done: Boolean,
  /** Added for this day only; not part of the exercises in settings. */
  val extra: Boolean = false,
) {
  fun toJson(): JSONObject =
    JSONObject().put("id", id).put("title", title).put("count", count).put("done", done).put("extra", extra)

  companion object {
    fun fromJson(o: JSONObject) = DayTask(
      o.getString("id"), o.getString("title"), o.getInt("count"), o.getBoolean("done"), o.optBoolean("extra", false),
    )
  }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

fun tasksToJson(tasks: List<DayTask>): JSONArray = JSONArray().also { a -> tasks.forEach { a.put(it.toJson()) } }

fun tasksFromJson(a: JSONArray): List<DayTask> = a.objects().map(DayTask::fromJson)

/** One calendar day. The sync protocol (see `server/`) sends it as a whole document. */
data class DayRecord(
  val date: String,
  val status: String = PENDING,
  val weightKg: Double? = null,
  val comment: String = "",
  val tasks: List<DayTask> = emptyList(),
  val updatedAt: Long = 0,
  /** Joined from the `steps` table, never written with the day. */
  val steps: Long? = null,
  /** Joined from the `health` table, never written with the day. */
  val health: JSONObject? = null,
) {
  fun toJson(): JSONObject = JSONObject()
    .put("date", date)
    .put("status", status)
    .put("weight_kg", weightKg ?: JSONObject.NULL)
    .put("comment", comment)
    .put("tasks", tasksToJson(tasks))
    .put("updated_at", updatedAt)

  companion object {
    fun fromJson(o: JSONObject) = DayRecord(
      date = o.getString("date"),
      status = o.getString("status"),
      weightKg = if (o.isNull("weight_kg")) null else o.getDouble("weight_kg"),
      comment = o.optString("comment", ""),
      tasks = o.optJSONArray("tasks")?.let(::tasksFromJson) ?: emptyList(),
      updatedAt = o.getLong("updated_at"),
    )
  }
}

data class StepsRecord(val date: String, val steps: Long, val updatedAt: Long) {
  fun toJson(): JSONObject = JSONObject().put("date", date).put("steps", steps).put("updated_at", updatedAt)

  companion object {
    fun fromJson(o: JSONObject) = StepsRecord(o.getString("date"), o.getLong("steps"), o.getLong("updated_at"))
  }
}

/** Daily health metrics as one JSON object, so new metrics need no schema change. */
data class HealthRecord(val date: String, val data: JSONObject, val updatedAt: Long) {
  fun toJson(): JSONObject = JSONObject().put("date", date).put("data", data).put("updated_at", updatedAt)

  companion object {
    fun fromJson(o: JSONObject) = HealthRecord(o.getString("date"), o.getJSONObject("data"), o.getLong("updated_at"))
  }
}

fun today(): String = LocalDate.now().toString()
