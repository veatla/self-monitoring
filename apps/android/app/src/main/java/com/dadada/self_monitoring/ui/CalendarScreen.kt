package com.dadada.self_monitoring.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.data.DONE
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.PENDING
import com.dadada.self_monitoring.data.SKIPPED
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val Russian = Locale.forLanguageTag("ru-RU")

private fun statusLabel(status: String) = when (status) {
  DONE -> "Выполнено"
  SKIPPED -> "Пропущено"
  else -> "Не выполнено"
}

private fun statusColor(status: String) = when (status) {
  DONE -> DoneColor
  SKIPPED -> SkippedColor
  else -> PendingColor
}

private class CalendarData(
  val records: Map<String, DayRecord>,
  val stepsGoal: Int,
  val stepsNote: String?,
  val healthNote: String?,
)

@Composable
fun CalendarScreen(app: App) {
  var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
  var selected by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
  val month = YearMonth.parse(monthText)

  val data = stored(app, monthText, selected) {
    // A wide range so the weight chart has history; the grid only reads the shown month.
    val records = app.db.daysRange(month.minusMonths(3).atDay(1).toString(), month.atEndOfMonth().toString())
      .associateBy { it.date }
      .toMutableMap()
    app.db.getDay(selected)?.let { records[selected] = it }
    CalendarData(
      records, app.settings.load().stepsGoal,
      app.db.getMeta("steps_status")?.ifEmpty { null },
      app.db.getMeta("health_status")?.ifEmpty { null },
    )
  } ?: return

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Section {
      MonthGrid(
        month, selected, data.records,
        onMonth = { monthText = it.toString() },
        onSelect = { selected = it.toString() },
        onToday = {
          monthText = YearMonth.now().toString()
          selected = LocalDate.now().toString()
        },
      )
    }
    DayDetails(app, selected, data)
    Section {
      val points = data.records.values.filter { it.weightKg != null }.sortedBy { it.date }.takeLast(90)
        .map { it.date to it.weightKg!! }
      LineChart("Вес, кг", points)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthGrid(
  month: YearMonth,
  selected: String,
  records: Map<String, DayRecord>,
  onMonth: (YearMonth) -> Unit,
  onSelect: (LocalDate) -> Unit,
  onToday: () -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text("Календарь", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
    OutlinedButton(onClick = onToday) { Text("Сегодня") }
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = { onMonth(month.minusMonths(1)) }) {
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий месяц")
    }
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
      val monthName = { m: Int ->
        java.time.Month.of(m).getDisplayName(TextStyle.FULL_STANDALONE, Russian).replaceFirstChar { it.uppercase(Russian) }
      }
      Picker(monthName(month.monthValue), (1..12).toList(), monthName) { onMonth(month.withMonth(it)) }
      val thisYear = LocalDate.now().year
      Picker(month.year.toString(), (thisYear + 1 downTo thisYear - 10).toList(), Int::toString) { onMonth(month.withYear(it)) }
    }
    IconButton(onClick = { onMonth(month.plusMonths(1)) }) {
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий месяц")
    }
  }
  Row(Modifier.fillMaxWidth()) {
    listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс").forEach {
      Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, color = Muted, style = MaterialTheme.typography.labelSmall)
    }
  }
  // Monday-first grid including the neighbouring days that fill the first and last week.
  val first = month.atDay(1)
  val start = first.minusDays((first.dayOfWeek.value - 1).toLong())
  val last = month.atEndOfMonth()
  var week = start
  while (!week.isAfter(last)) {
    Row(Modifier.fillMaxWidth()) {
      for (i in 0L until 7L) {
        val date = week.plusDays(i)
        val inside = YearMonth.from(date) == month
        val status = records[date.toString()]?.status
        val shape = RoundedCornerShape(8.dp)
        Box(
          Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(shape)
            .background(if (status != null && inside) statusColor(status) else Color.Transparent)
            .border(
              width = if (date.toString() == selected) 2.dp else 0.dp,
              color = if (date.toString() == selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
              shape = shape,
            )
            .clickable {
              if (!inside) onMonth(YearMonth.from(date))
              onSelect(date)
            }
            .alpha(if (inside) 1f else 0.4f),
          contentAlignment = Alignment.Center,
        ) { Text(date.dayOfMonth.toString()) }
      }
    }
    week = week.plusWeeks(1)
  }
  FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    listOf(DONE, SKIPPED, PENDING).forEach {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.size(12.dp).background(statusColor(it), RoundedCornerShape(3.dp)))
        Note(statusLabel(it).lowercase(Russian))
      }
    }
  }
}

@Composable
private fun <T> Picker(label: String, options: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
  var open by remember { mutableStateOf(false) }
  Box {
    TextButton(onClick = { open = true }) { Text("$label ▾") }
    DropdownMenu(open, onDismissRequest = { open = false }) {
      options.forEach { option ->
        DropdownMenuItem(text = { Text(name(option)) }, onClick = {
          open = false
          onPick(option)
        })
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetails(app: App, selected: String, data: CalendarData) {
  val record = data.records[selected]
  val isToday = selected == LocalDate.now().toString()
  val notes = rememberNotes(record ?: DayRecord(selected))
  var message by remember(selected) { mutableStateOf("") }
  val scope = rememberCoroutineScope()

  fun edit(success: String, block: () -> Unit) {
    scope.launch {
      val error = attempt(block)
      message = error ?: success
      if (error == null) app.localChange()
    }
  }

  Section(selected) {
    Note(record?.let { statusLabel(it.status) } ?: "Нет записи")
    Row {
      Text("Шаги", Modifier.weight(1f))
      Note((record?.steps?.toString() ?: "нет данных") + if (data.stepsGoal > 0) " / ${data.stepsGoal}" else "")
    }
    val steps = record?.steps
    val progress = if (steps != null && data.stepsGoal > 0) (steps.toFloat() / data.stepsGoal).coerceAtMost(1f) else 0f
    LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth())
    if (data.stepsNote != null && isToday && steps == null) Note(data.stepsNote)
    HealthSummary(record?.health, if (isToday) data.healthNote else null)
    record?.tasks?.forEach {
      Text("${if (it.done) "✓" else "○"} ${it.title}: ${it.count}", color = if (it.done) MaterialTheme.colorScheme.onSurface else Muted)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = { edit("") { app.days.setStatus(selected, DONE) } }) { Text("Выполнено") }
      FilledTonalButton(onClick = { edit("") { app.days.setStatus(selected, SKIPPED) } }) { Text("Пропущено") }
      FilledTonalButton(onClick = { edit("") { app.days.setStatus(selected, PENDING) } }) { Text("Сбросить") }
    }
    OutlinedTextField(
      notes.weight, notes.setWeight, label = { Text("Вес, кг") }, singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
    OutlinedTextField(notes.comment, notes.setComment, Modifier.fillMaxWidth(), label = { Text("Комментарий") }, minLines = 4)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Button(onClick = { edit("Сохранено") { app.days.saveNotes(selected, parseWeight(notes.weight), notes.comment) } }) {
        Text("Сохранить")
      }
      Note(message)
    }
  }
}
