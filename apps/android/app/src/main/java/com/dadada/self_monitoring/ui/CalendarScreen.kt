package com.dadada.self_monitoring.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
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
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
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

private fun monthName(month: Int, style: TextStyle = TextStyle.FULL_STANDALONE) =
  Month.of(month).getDisplayName(style, Russian).replaceFirstChar { it.uppercase(Russian) }

private fun dateTitle(date: String): String {
  val day = LocalDate.parse(date)
  val pattern = if (day.year == LocalDate.now().year) "d MMMM, EEEE" else "d MMMM yyyy, EEEE"
  return DateTimeFormatter.ofPattern(pattern, Russian).format(day)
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
  var picking by rememberSaveable { mutableStateOf(false) }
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

  fun today() {
    monthText = YearMonth.now().toString()
    selected = LocalDate.now().toString()
  }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(verticalAlignment = Alignment.Bottom) {
      Box(Modifier.weight(1f)) {
        Row(
          Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Выбрать месяц и год") { picking = true },
          verticalAlignment = Alignment.Bottom,
        ) {
          ScreenTitle(monthName(month.monthValue), overline = "${month.year} год")
          Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.padding(bottom = 14.dp), tint = Muted)
        }
      }
      TextButton(onClick = ::today) { Text("Сегодня") }
      IconButton(onClick = { monthText = month.minusMonths(1).toString() }) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий месяц")
      }
      IconButton(onClick = { monthText = month.plusMonths(1).toString() }) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий месяц")
      }
    }
    Panel {
      MonthGrid(
        month, selected, data.records,
        onMonth = { monthText = it.toString() },
        onSelect = { selected = it.toString() },
      )
    }
    DayDetails(app, selected, data)
    Panel {
      val points = data.records.values.filter { it.weightKg != null }.sortedBy { it.date }.takeLast(90)
        .map { it.date to it.weightKg!! }
      LineChart("Вес, кг", points)
    }
    Box(Modifier.height(8.dp))
  }

  if (picking) {
    MonthPicker(month, onPick = { monthText = it.toString() }, onDismiss = { picking = false })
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
) {
  val shown by rememberUpdatedState(month)
  val change by rememberUpdatedState(onMonth)
  Column(
    // Swiping across the grid turns the months.
    Modifier.pointerInput(Unit) {
      var dragged = 0f
      detectHorizontalDragGestures(
        onDragStart = { dragged = 0f },
        onDragEnd = {
          if (dragged > 60.dp.toPx()) change(shown.minusMonths(1))
          if (dragged < -60.dp.toPx()) change(shown.plusMonths(1))
        },
      ) { _, amount -> dragged += amount }
    },
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(Modifier.fillMaxWidth()) {
      listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс").forEach {
        Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, color = Muted, style = MaterialTheme.typography.labelSmall)
      }
    }
    // Monday-first grid including the neighbouring days that fill the first and last week.
    val first = month.atDay(1)
    val start = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val last = month.atEndOfMonth()
    val today = LocalDate.now()
    var week = start
    while (!week.isAfter(last)) {
      Row(Modifier.fillMaxWidth()) {
        for (i in 0L until 7L) {
          val date = week.plusDays(i)
          val inside = YearMonth.from(date) == month
          val status = records[date.toString()]?.status?.takeIf { inside }
          val isSelected = date.toString() == selected
          Box(
            Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
              .border(2.dp, if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
              .clickable {
                if (!inside) onMonth(YearMonth.from(date))
                onSelect(date)
              }
              .padding(5.dp)
              .background(if (status != null) statusColor(status) else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              date.dayOfMonth.toString(),
              color = when {
                status == DONE || status == SKIPPED -> MaterialTheme.colorScheme.onPrimary
                date == today -> Accent
                inside -> MaterialTheme.colorScheme.onSurface
                else -> Muted.copy(alpha = 0.4f)
              },
              fontWeight = if (date == today) FontWeight.ExtraBold else FontWeight.Normal,
            )
          }
        }
      }
      week = week.plusWeeks(1)
    }
    FlowRow(
      Modifier.padding(top = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      listOf(DONE, SKIPPED, PENDING).forEach {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Box(Modifier.size(10.dp).background(if (it == PENDING) Muted else statusColor(it), CircleShape))
          Note(statusLabel(it).lowercase(Russian))
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MonthPicker(month: YearMonth, onPick: (YearMonth) -> Unit, onDismiss: () -> Unit) {
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("Месяц", style = MaterialTheme.typography.titleMedium)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
        (1..12).forEach {
          FilterChip(it == month.monthValue, onClick = { onPick(month.withMonth(it)) }, label = { Text(monthName(it)) })
        }
      }
      Text("Год", style = MaterialTheme.typography.titleMedium)
      val thisYear = LocalDate.now().year
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (thisYear + 1 downTo thisYear - 10).forEach {
          FilterChip(it == month.year, onClick = { onPick(month.withYear(it)) }, label = { Text(it.toString()) })
        }
      }
      Button(onClick = onDismiss, Modifier.fillMaxWidth().height(52.dp)) { Text("Показать") }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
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

  Panel {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(dateTitle(selected), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
      if (record == null) Note("Нет записи")
    }
    val statuses = listOf(DONE to "Выполнено", SKIPPED to "Пропущено", PENDING to "Не выполнено")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
      statuses.forEachIndexed { i, (status, label) ->
        val color = if (status == PENDING) MaterialTheme.colorScheme.surfaceVariant else statusColor(status)
        SegmentedButton(
          selected = record?.status == status,
          onClick = { edit("") { app.days.setStatus(selected, status) } },
          shape = SegmentedButtonDefaults.itemShape(i, statuses.size),
          colors = SegmentedButtonDefaults.colors(
            activeContainerColor = color,
            activeContentColor = if (status == PENDING) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
          ),
          icon = {},
        ) { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
      }
    }
    record?.tasks?.forEach {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(
          if (it.done) Icons.Filled.Check else Icons.Filled.RadioButtonUnchecked,
          if (it.done) "сделано" else "не сделано",
          Modifier.size(18.dp), tint = if (it.done) Accent else Muted,
        )
        Text(it.title, Modifier.weight(1f), color = if (it.done) MaterialTheme.colorScheme.onSurface else Muted)
        Text("${it.count}", style = MaterialTheme.typography.titleMedium)
      }
    }
  }

  Panel {
    val steps = record?.steps
    val progress = if (steps != null && data.stepsGoal > 0) (steps.toFloat() / data.stepsGoal).coerceAtMost(1f) else 0f
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Column(Modifier.weight(1f)) {
        Note("Шаги")
        Text(steps?.let { "%,d".format(Russian, it) } ?: "нет данных", style = MaterialTheme.typography.headlineMedium)
      }
      if (data.stepsGoal > 0) Note("цель ${"%,d".format(Russian, data.stepsGoal)}", Modifier.padding(bottom = 6.dp))
    }
    LinearProgressIndicator(
      progress = { progress }, Modifier.fillMaxWidth().height(10.dp),
      trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {},
    )
    if (data.stepsNote != null && isToday && steps == null) Note(data.stepsNote)
  }

  HealthSummary(record?.health, if (isToday) data.healthNote else null)

  Panel("Заметки о дне") {
    Field(notes.weight, notes.setWeight, "Вес, кг", Modifier.fillMaxWidth(), keyboard = KeyboardType.Decimal)
    Field(notes.comment, notes.setComment, "Комментарий", Modifier.fillMaxWidth(), minLines = 3)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Button(onClick = { edit("Сохранено") { app.days.saveNotes(selected, parseWeight(notes.weight), notes.comment) } }) {
        Text("Сохранить")
      }
      Note(message)
    }
  }
}
