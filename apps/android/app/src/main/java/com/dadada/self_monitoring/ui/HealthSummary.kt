package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.data.objects
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WorkoutLabels = mapOf(
  "walking" to "Ходьба",
  "running" to "Бег",
  "running_treadmill" to "Бег на дорожке",
  "biking" to "Велосипед",
  "biking_stationary" to "Велотренажёр",
  "hiking" to "Поход",
  "swimming_pool" to "Плавание в бассейне",
  "swimming_open_water" to "Плавание на открытой воде",
  "yoga" to "Йога",
  "strength_training" to "Силовая тренировка",
  "high_intensity_interval_training" to "Интервальная тренировка",
  "elliptical" to "Эллипс",
  "rowing_machine" to "Гребной тренажёр",
  "stair_climbing" to "Подъём по лестнице",
  "pilates" to "Пилатес",
  "dancing" to "Танцы",
)

private fun duration(minutes: Long) = "%d ч %02d мин".format(Locale.ROOT, minutes / 60, minutes % 60)

private fun clock(ms: Long): String =
  DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** Only metrics that arrived are listed, so a missing sensor leaves no empty rows. */
fun healthRows(h: JSONObject): List<Pair<String, String>> {
  fun number(key: String, digits: Int = 0): String? =
    if (h.has(key)) "%.${digits}f".format(Locale.ROOT, h.getDouble(key)) else null
  fun minutes(key: String): String? = if (h.has(key)) duration(h.getLong(key)) else null

  return buildList {
    number("hr_avg")?.let { add("Пульс, средний" to "$it уд/мин (${number("hr_min") ?: "?"}–${number("hr_max") ?: "?"})") }
    number("spo2_avg", 1)?.let { add("Кислород в крови, средний" to "$it %") }
    val systolic = number("bp_sys_avg")
    val diastolic = number("bp_dia_avg")
    if (systolic != null && diastolic != null) add("Давление, среднее" to "$systolic/$diastolic мм рт. ст.")
    number("weight_kg", 1)?.let { add("Вес (устройство)" to "$it кг") }
    minutes("sleep_min")?.let { total ->
      val woke = if (h.has("sleep_end")) ", проснулись в ${h.getString("sleep_end")}" else ""
      val parts = listOfNotNull(minutes("sleep_deep_min")?.let { "глубокий $it" }, minutes("sleep_rem_min")?.let { "REM $it" })
      add("Сон" to total + woke + if (parts.isEmpty()) "" else " (${parts.joinToString(", ")})")
    }
    number("calories_active")?.let { add("Активные калории" to "$it ккал") }
    number("calories_total")?.let { add("Калории всего" to "$it ккал") }
    minutes("active_min")?.let { add("Время активности" to it) }
  }
}

@Composable
fun HealthSummary(health: JSONObject?, note: String?) {
  Text("Здоровье")
  val rows = health?.let(::healthRows).orEmpty()
  val workouts = health?.optJSONArray("workouts")?.objects().orEmpty()
  rows.forEach { (label, value) ->
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      Note(label)
      Text(value, Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
  }
  workouts.forEach {
    val title = it.optString("title").ifEmpty { WorkoutLabels[it.optString("type")] ?: "Тренировка" }
    val start = it.getLong("start")
    val end = it.getLong("end")
    Note("$title: ${clock(start)}–${clock(end)}, ${(end - start + 30_000) / 60_000} мин")
  }
  if (rows.isEmpty() && workouts.isEmpty()) Note("нет данных")
  if (note != null) Note(note)
}
