package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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

private data class Metric(val icon: ImageVector, val label: String, val value: String, val detail: String? = null)

/** Only metrics that arrived are listed, so a missing sensor leaves no empty tiles. */
private fun metrics(h: JSONObject): List<Metric> {
  fun number(key: String, digits: Int = 0): String? =
    if (h.has(key)) "%.${digits}f".format(Locale.ROOT, h.getDouble(key)) else null
  fun minutes(key: String): String? = if (h.has(key)) duration(h.getLong(key)) else null

  return buildList {
    number("hr_avg")?.let {
      add(Metric(Icons.Filled.Favorite, "Пульс, средний", "$it уд/мин", "от ${number("hr_min") ?: "?"} до ${number("hr_max") ?: "?"}"))
    }
    number("spo2_avg", 1)?.let { add(Metric(Icons.Filled.Air, "Кислород в крови", "$it %", "в среднем")) }
    val systolic = number("bp_sys_avg")
    val diastolic = number("bp_dia_avg")
    if (systolic != null && diastolic != null) {
      add(Metric(Icons.Filled.Speed, "Давление, среднее", "$systolic/$diastolic", "мм рт. ст."))
    }
    number("weight_kg", 1)?.let { add(Metric(Icons.Filled.MonitorWeight, "Вес (устройство)", "$it кг")) }
    minutes("sleep_min")?.let { total ->
      val detail = listOfNotNull(
        if (h.has("sleep_end")) "проснулись в ${h.getString("sleep_end")}" else null,
        minutes("sleep_deep_min")?.let { "глубокий $it" },
        minutes("sleep_rem_min")?.let { "REM $it" },
      ).joinToString("\n")
      add(Metric(Icons.Filled.Bedtime, "Сон", total, detail.ifEmpty { null }))
    }
    number("calories_active")?.let { add(Metric(Icons.Filled.Bolt, "Активные калории", "$it ккал")) }
    number("calories_total")?.let { add(Metric(Icons.Filled.LocalFireDepartment, "Калории всего", "$it ккал")) }
    minutes("active_min")?.let { add(Metric(Icons.Filled.Timer, "Время активности", it)) }
  }
}

@Composable
fun HealthSummary(health: JSONObject?, note: String?) {
  val tiles = health?.let(::metrics).orEmpty()
  val workouts = health?.optJSONArray("workouts")?.objects().orEmpty()
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Здоровье", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleLarge)
    tiles.chunked(2).forEach { pair ->
      Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        pair.forEach { MetricTile(it, Modifier.weight(1f).fillMaxHeight()) }
        if (pair.size == 1) Box(Modifier.weight(1f))
      }
    }
    workouts.forEach {
      val title = it.optString("title").ifEmpty { WorkoutLabels[it.optString("type")] ?: "Тренировка" }
      val start = it.getLong("start")
      val end = it.getLong("end")
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
          Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = ChartColor)
          Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Note("${clock(start)}–${clock(end)}")
          }
          Text("${(end - start + 30_000) / 60_000} мин", style = MaterialTheme.typography.titleMedium)
        }
      }
    }
    if (tiles.isEmpty() && workouts.isEmpty()) Note("нет данных")
    if (note != null) Note(note)
  }
}

@Composable
private fun MetricTile(metric: Metric, modifier: Modifier) {
  Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Icon(metric.icon, contentDescription = null, Modifier.size(20.dp), tint = ChartColor)
      Note(metric.label)
      Text(metric.value, style = MaterialTheme.typography.titleLarge)
      metric.detail?.let { Note(it) }
    }
  }
}
