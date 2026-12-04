package com.dadada.self_monitoring.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import java.util.UUID

private data class TaskInput(val id: String, val title: String, val count: String)

@Composable
fun SettingsScreen(app: App) {
  // The form is filled once, so a sync arriving while typing does not overwrite it.
  var initial by remember { mutableStateOf<Settings?>(null) }
  val loaded = stored(app) { app.settings.load() }
  if (initial == null) initial = loaded
  initial?.let { SettingsForm(app, it) }
}

@Composable
private fun SettingsForm(app: App, initial: Settings) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val tasks = remember {
    mutableStateListOf<TaskInput>().apply { addAll(initial.tasks.map { TaskInput(it.id, it.title, it.count.toString()) }) }
  }
  var stepsGoal by remember { mutableStateOf(initial.stepsGoal.toString()) }
  var reminders by remember { mutableStateOf(initial.reminderTimes.joinToString(", ")) }
  var report by remember { mutableStateOf(initial.reportTime) }
  var sound by remember { mutableStateOf(initial.reminderSound) }
  var eyes by remember { mutableStateOf(initial.eyesBreakEnabled) }
  var interval by remember { mutableStateOf(initial.breakIntervalMin.toString()) }
  var duration by remember { mutableStateOf(initial.breakDurationSec.toString()) }
  var status by remember { mutableStateOf("") }
  var syncStatus by remember { mutableStateOf("") }

  fun save() {
    scope.launch {
      val error = attempt {
        val times = reminders.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        require((times + report.trim()).all { parseTime(it) != null }) { "Время должно быть в формате ЧЧ:ММ, например 18:00" }
        val newTasks = tasks.map {
          val count = it.count.toIntOrNull()
          require(it.title.isNotBlank() && count != null && count > 0) { "У каждого упражнения нужны название и количество" }
          Task(it.id, it.title.trim(), count)
        }
        fun positive(text: String, min: Int, name: String): Int {
          val value = text.toIntOrNull()
          require(value != null && value >= min) { "$name: не меньше $min" }
          return value
        }
        val goal = positive(stepsGoal, 0, "Цель по шагам")
        val every = positive(interval, 1, "Интервал отдыха, минут")
        val length = positive(duration, 5, "Длительность отдыха, секунд")
        app.settings.update {
          it.copy(
            tasks = newTasks, stepsGoal = goal, reminderTimes = times, reportTime = report.trim(), reminderSound = sound,
            eyesBreakEnabled = eyes, breakIntervalMin = every, breakDurationSec = length,
          )
        }
        Scheduler.scheduleAll(app)
      }
      status = error ?: "Сохранено"
      if (error == null) {
        EyeRestService.apply(app)
        app.dataChanged()
      }
    }
  }

  val number = KeyboardOptions(keyboardType = KeyboardType.Number)

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Section("Упражнения") {
      tasks.forEachIndexed { i, task ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(task.title, { tasks[i] = task.copy(title = it) }, Modifier.weight(1f), label = { Text("Название") }, singleLine = true)
          OutlinedTextField(task.count, { tasks[i] = task.copy(count = it) }, Modifier.width(80.dp), singleLine = true, keyboardOptions = number)
          IconButton(onClick = { tasks.removeAt(i) }) { Icon(Icons.Filled.Delete, "Удалить") }
        }
      }
      FilledTonalButton(onClick = { tasks.add(TaskInput(UUID.randomUUID().toString(), "", "10")) }) { Text("Добавить упражнение") }
    }
    Section("Шаги") {
      OutlinedTextField(stepsGoal, { stepsGoal = it }, label = { Text("Цель на день, шагов") }, singleLine = true, keyboardOptions = number)
    }
    Section("Уведомления") {
      OutlinedTextField(reminders, { reminders = it }, Modifier.fillMaxWidth(), label = { Text("Напоминания (время через запятую)") }, singleLine = true)
      OutlinedTextField(report, { report = it }, label = { Text("Отправка отчёта за день") }, singleLine = true)
      var open by remember { mutableStateOf(false) }
      Box {
        OutlinedButton(onClick = { open = true }) { Text("Звук: ${Notifications.SOUNDS[sound] ?: sound} ▾") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
          Notifications.SOUNDS.forEach { (key, title) ->
            DropdownMenuItem(text = { Text(title) }, onClick = {
              sound = key
              open = false
            })
          }
        }
      }
      Note("С первого времени напоминания уведомление висит, пока упражнения не сделаны.")
    }
    Section("Отдых для глаз") {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(eyes, { eyes = it })
        Text("Включён")
      }
      OutlinedTextField(interval, { interval = it }, label = { Text("Интервал, минут") }, singleLine = true, keyboardOptions = number)
      OutlinedTextField(duration, { duration = it }, label = { Text("Длительность, секунд") }, singleLine = true, keyboardOptions = number)
      Note("Считается только время с включённым экраном. Экран, выключенный дольше длительности отдыха, начинает отсчёт заново.")
      FilledTonalButton(onClick = { context.startActivity(Intent(context, RestActivity::class.java)) }) {
        Text("Показать экран отдыха сейчас")
      }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Button(onClick = ::save) { Text("Сохранить") }
      Note(status)
    }
    Section("Синхронизация") {
      Note("Вы вошли как ${initial.syncUsername}")
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
          syncStatus = "Синхронизация..."
          scope.launch { syncStatus = attempt { app.syncNow() } ?: "Синхронизировано" }
        }) { Text("Синхронизировать") }
        FilledTonalButton(onClick = {
          scope.launch {
            attempt { app.sync.logout() }
            app.galleryLock.clear()
            app.dataChanged()
          }
        }) { Text("Выйти") }
      }
      if (syncStatus.isNotEmpty()) Note(syncStatus)
    }
  }
}
