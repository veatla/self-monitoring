package com.dadada.self_monitoring.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.EyeRestService
import com.dadada.self_monitoring.Notifications
import com.dadada.self_monitoring.RestActivity
import com.dadada.self_monitoring.Scheduler
import com.dadada.self_monitoring.data.Settings
import com.dadada.self_monitoring.data.Task
import com.dadada.self_monitoring.parseTime
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private data class TaskInput(val id: String, val title: String, val count: String)

/** Everything the form edits, in a shape that can be compared to what is saved. */
private data class Form(
  val tasks: List<TaskInput>,
  val stepsGoal: String,
  val reminders: List<String>,
  val report: String,
  val sound: String,
  val eyes: Boolean,
  val interval: String,
  val duration: String,
)

private fun Settings.toForm() = Form(
  tasks.map { TaskInput(it.id, it.title, it.count.toString()) },
  stepsGoal.toString(), reminderTimes, reportTime, reminderSound,
  eyesBreakEnabled, breakIntervalMin.toString(), breakDurationSec.toString(),
)

@Composable
fun SettingsScreen(app: App) {
  // The form is filled once, so a sync arriving while typing does not overwrite it.
  var initial by remember { mutableStateOf<Settings?>(null) }
  val loaded = stored(app) { app.settings.load() }
  if (initial == null) initial = loaded
  initial?.let { SettingsForm(app, it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsForm(app: App, initial: Settings) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var saved by remember { mutableStateOf(initial.toForm()) }
  val tasks = remember { mutableStateListOf<TaskInput>().apply { addAll(saved.tasks) } }
  val reminders = remember { mutableStateListOf<String>().apply { addAll(saved.reminders) } }
  var stepsGoal by remember { mutableStateOf(saved.stepsGoal) }
  var report by remember { mutableStateOf(saved.report) }
  var sound by remember { mutableStateOf(saved.sound) }
  var eyes by remember { mutableStateOf(saved.eyes) }
  var interval by remember { mutableStateOf(saved.interval) }
  var duration by remember { mutableStateOf(saved.duration) }
  var status by remember { mutableStateOf("") }
  var syncStatus by remember { mutableStateOf("") }
  /** Index of the reminder being changed, -1 for a new one, -2 for the report time. */
  var timeFor by remember { mutableStateOf<Int?>(null) }
  var soundOpen by remember { mutableStateOf(false) }

  fun current() = Form(tasks.toList(), stepsGoal, reminders.toList(), report, sound, eyes, interval, duration)
  val changed = current() != saved

  fun save() {
    val form = current()
    scope.launch {
      val error = attempt {
        require((form.reminders + form.report).all { parseTime(it) != null }) { "Время должно быть в формате ЧЧ:ММ, например 18:00" }
        val newTasks = form.tasks.map {
          val count = it.count.toIntOrNull()
          require(it.title.isNotBlank() && count != null && count > 0) { "У каждого упражнения нужны название и количество" }
          Task(it.id, it.title.trim(), count)
        }
        fun positive(text: String, min: Int, name: String): Int {
          val value = text.toIntOrNull()
          require(value != null && value >= min) { "$name: не меньше $min" }
          return value
        }
        val goal = positive(form.stepsGoal, 0, "Цель по шагам")
        val every = positive(form.interval, 1, "Интервал отдыха, минут")
        val length = positive(form.duration, 5, "Длительность отдыха, секунд")
        app.settings.update {
          it.copy(
            tasks = newTasks, stepsGoal = goal, reminderTimes = form.reminders, reportTime = form.report,
            reminderSound = form.sound, eyesBreakEnabled = form.eyes, breakIntervalMin = every, breakDurationSec = length,
          )
        }
        Scheduler.scheduleAll(app)
      }
      status = error ?: "Сохранено"
      if (error == null) {
        saved = form
        EyeRestService.apply(app)
        app.dataChanged()
      }
    }
  }

  Column(Modifier.fillMaxSize()) {
    Column(
      Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ScreenTitle("Настройки")

      Panel("Упражнения") {
        tasks.forEachIndexed { i, task ->
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (i > 0) HorizontalDivider()
            Field(task.title, { tasks[i] = task.copy(title = it) }, "Название", Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
              Stepper(task.count, { tasks[i] = task.copy(count = it) }, "Количество")
              Box(Modifier.weight(1f))
              IconButton(onClick = { tasks.removeAt(i) }) { Icon(Icons.Filled.DeleteOutline, "Удалить", tint = Muted) }
            }
          }
        }
        FilledTonalButton(onClick = { tasks.add(TaskInput(UUID.randomUUID().toString(), "", "10")) }, Modifier.fillMaxWidth()) {
          Text("Добавить упражнение")
        }
      }

      Panel("Шаги") {
        Field(stepsGoal, { stepsGoal = it }, "Цель на день, шагов", Modifier.fillMaxWidth(), keyboard = KeyboardType.Number)
      }

      Panel("Напоминания") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          reminders.forEachIndexed { i, time ->
            InputChip(
              selected = false,
              colors = InputChipDefaults.inputChipColors(labelColor = MaterialTheme.colorScheme.onSurface),
              onClick = { timeFor = i },
              label = { Text(time, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp)) },
              trailingIcon = {
                Icon(Icons.Filled.Close, "Убрать $time", Modifier.size(18.dp).clickable { reminders.removeAt(i) })
              },
            )
          }
          AssistChip(
            onClick = { timeFor = -1 },
            label = { Text("Добавить", Modifier.padding(vertical = 8.dp)) },
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp)) },
          )
        }
        Note("С первого времени напоминания уведомление висит, пока упражнения не сделаны.")
        HorizontalDivider()
        SettingRow("Отправка отчёта за день", report) { timeFor = -2 }
        SettingRow("Звук", Notifications.SOUNDS[sound] ?: sound) { soundOpen = true }
      }

      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Отдых для глаз", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
          Switch(eyes, { eyes = it })
        }
        if (eyes) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Интервал, минут", Modifier.weight(1f))
            Stepper(interval, { interval = it }, "Интервал", step = 5)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Длительность, секунд", Modifier.weight(1f))
            Stepper(duration, { duration = it }, "Длительность", step = 5, min = 5)
          }
          Note("Считается только время с включённым экраном. Экран, выключенный дольше длительности отдыха, начинает отсчёт заново.")
        }
        OutlinedButton(onClick = { context.startActivity(Intent(context, RestActivity::class.java)) }, Modifier.fillMaxWidth()) {
          Text("Показать экран отдыха сейчас")
        }
      }

      Panel("Синхронизация") {
        Note("Вы вошли как ${initial.syncUsername}")
        FilledTonalButton(onClick = {
          syncStatus = "Синхронизация..."
          scope.launch { syncStatus = attempt { app.syncNow() } ?: "Синхронизировано" }
        }, Modifier.fillMaxWidth()) { Text("Синхронизировать") }
        if (syncStatus.isNotEmpty()) Note(syncStatus)
        TextButton(onClick = {
          scope.launch {
            attempt { app.sync.logout() }
            app.galleryLock.clear()
            app.dataChanged()
          }
        }, Modifier.fillMaxWidth()) { Text("Выйти", color = MaterialTheme.colorScheme.error) }
      }
      Box(Modifier.height(8.dp))
    }

    // Appears only when there is something to save, or something to say about the last save.
    if (changed || status.isNotEmpty()) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (status.isNotEmpty() && (status != "Сохранено" || !changed)) {
          if (status == "Сохранено") Note(status) else ErrorText(status)
        }
        if (changed) Button(onClick = ::save, Modifier.fillMaxWidth().height(52.dp)) { Text("Сохранить") }
      }
    }
  }

  timeFor?.let { target ->
    val time = when (target) {
      -2 -> report
      -1 -> "12:00"
      else -> reminders[target]
    }
    TimeDialog(time, onDismiss = { timeFor = null }) { picked ->
      when (target) {
        -2 -> report = picked
        -1 -> reminders.add(picked)
        else -> reminders[target] = picked
      }
      val ordered = reminders.distinct().sortedBy { parseTime(it) ?: java.time.LocalTime.MAX }
      reminders.clear()
      reminders.addAll(ordered)
      timeFor = null
    }
  }

  if (soundOpen) SoundSheet(sound, onPick = { sound = it }, onDismiss = { soundOpen = false })
}

@Composable
private fun SettingRow(title: String, value: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Note(title)
      Text(value, style = MaterialTheme.typography.titleMedium)
    }
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
  val start = parseTime(time)
  val state = rememberTimePickerState(start?.hour ?: 12, start?.minute ?: 0, is24Hour = true)
  TimePickerDialog(
    onDismissRequest = onDismiss,
    title = { Text("Время", Modifier.padding(bottom = 20.dp), style = MaterialTheme.typography.titleMedium) },
    confirmButton = {
      TextButton(onClick = { onPick("%02d:%02d".format(Locale.ROOT, state.hour, state.minute)) }) { Text("Готово") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
  ) { TimePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundSheet(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
      Text("Звук напоминаний", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
      Notifications.SOUNDS.forEach { (key, title) ->
        Row(
          Modifier.fillMaxWidth().selectable(key == selected, role = Role.RadioButton) {
            onPick(key)
            onDismiss()
          }.padding(horizontal = 20.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          RadioButton(key == selected, onClick = null)
          Text(title)
        }
      }
    }
  }
}
