package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.data.DONE
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.SKIPPED
import kotlinx.coroutines.launch

/** Weight and comment inputs that follow the stored values unless edited here. */
class Notes(
  val weight: String,
  val comment: String,
  val setWeight: (String) -> Unit,
  val setComment: (String) -> Unit,
)

@Composable
fun rememberNotes(record: DayRecord?): Notes {
  var date by rememberSaveable { mutableStateOf("") }
  var weight by rememberSaveable { mutableStateOf("") }
  var comment by rememberSaveable { mutableStateOf("") }
  var storedWeight by rememberSaveable { mutableStateOf("") }
  var storedComment by rememberSaveable { mutableStateOf("") }
  LaunchedEffect(record?.date, record?.weightKg, record?.comment) {
    if (record == null) return@LaunchedEffect
    val newWeight = record.weightKg?.let(::formatNumber) ?: ""
    val otherDay = record.date != date
    if (otherDay || weight == storedWeight) weight = newWeight
    if (otherDay || comment == storedComment) comment = record.comment
    date = record.date
    storedWeight = newWeight
    storedComment = record.comment
  }
  return Notes(weight, comment, { weight = it }, { comment = it })
}

@Composable
fun TodayScreen(app: App, onFinished: () -> Unit) {
  val day = stored(app) { app.days.todayRecord() } ?: return
  val notes = rememberNotes(day)
  var extraTitle by rememberSaveable { mutableStateOf("") }
  var extraCount by rememberSaveable { mutableStateOf("10") }
  var error by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val remaining = day.tasks.count { !it.done }

  fun edit(then: () -> Unit = {}, block: () -> Unit) {
    busy = true
    scope.launch {
      error = attempt(block)
      busy = false
      if (error == null) {
        app.localChange()
        then()
      }
    }
  }

  fun finish(status: String) = edit(onFinished) {
    app.days.finalize(status, parseWeight(notes.weight), notes.comment)
  }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Section("Сегодня") {
      Note(
        when (day.status) {
          DONE -> "Сегодня уже выполнено"
          SKIPPED -> "Сегодня пропущено"
          else -> "Осталось: $remaining"
        }
      )
      day.tasks.forEach { task ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Row(
            Modifier.weight(1f).toggleable(task.done, role = Role.Checkbox) { done ->
              edit { app.days.setTaskDone(task.id, done) }
            }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Checkbox(task.done, onCheckedChange = null)
            Text(
              "${task.title}: ${task.count}",
              style = MaterialTheme.typography.titleMedium,
              textDecoration = if (task.done) TextDecoration.LineThrough else null,
              color = if (task.done) Muted else MaterialTheme.colorScheme.onSurface,
            )
          }
          if (task.extra) {
            IconButton(onClick = { edit { app.days.removeExtraTask(task.id) } }) {
              Icon(Icons.Filled.Close, "Убрать упражнение")
            }
          }
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(extraTitle, { extraTitle = it }, Modifier.weight(1f), label = { Text("Ещё на сегодня") }, singleLine = true)
        OutlinedTextField(
          extraCount, { extraCount = it }, Modifier.width(72.dp), singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        FilledTonalIconButton(onClick = {
          val title = extraTitle
          val count = extraCount.toIntOrNull() ?: 0
          edit({ extraTitle = "" }) { app.days.addExtraTask(title, count) }
        }) { Icon(Icons.Filled.Add, "Добавить") }
      }
      OutlinedTextField(
        notes.weight, notes.setWeight, label = { Text("Вес, кг (необязательно)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      )
      OutlinedTextField(
        notes.comment, notes.setComment, Modifier.fillMaxWidth(), label = { Text("Комментарий (необязательно)") }, minLines = 3,
      )
      error?.let { ErrorText(it) }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { finish(DONE) }, enabled = remaining == 0 && day.tasks.isNotEmpty() && !busy) { Text("Готово") }
        FilledTonalButton(onClick = { finish(SKIPPED) }, enabled = !busy) { Text("Пропустить на этот раз") }
      }
      Note("Если пропустить и ничего не сделать, день будет отмечен как пропущенный.")
    }
  }
}
