package com.dadada.self_monitoring.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.data.DONE
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.DayTask
import com.dadada.self_monitoring.data.SKIPPED
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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

private fun todayTitle(): String =
  DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru-RU")).format(LocalDate.now())

@Composable
fun TodayScreen(app: App, onFinished: () -> Unit) {
  val day = stored(app) { app.days.todayRecord() } ?: return
  val notes = rememberNotes(day)
  var adding by rememberSaveable { mutableStateOf(false) }
  var notesOpen by rememberSaveable { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val done = day.tasks.count { it.done }
  val remaining = day.tasks.size - done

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

  Column(Modifier.fillMaxSize()) {
    Column(
      Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ScreenTitle("Сегодня", overline = todayTitle().replaceFirstChar { it.uppercase() })
      Hero(day.status, done, day.tasks.size)

      day.tasks.forEach { task ->
        TaskCard(
          task,
          onToggle = { checked -> edit { app.days.setTaskDone(task.id, checked) } },
          onRemove = if (task.extra) {
            { edit { app.days.removeExtraTask(task.id) } }
          } else {
            null
          },
        )
      }
      FilledTonalButton(onClick = { adding = true }, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) {
        Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp))
        Text("Ещё на сегодня")
      }

      NotesPanel(notes, notesOpen, onToggle = { notesOpen = !notesOpen })
      error?.let { ErrorText(it) }
      Note(
        "Если пропустить и ничего не сделать, день будет отмечен как пропущенный.",
        Modifier.padding(bottom = 12.dp),
      )
    }
    // The decision about the day stays within reach of the thumb.
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = { finish(SKIPPED) }, Modifier.height(56.dp), enabled = !busy) {
        Text("Пропустить на этот раз", color = Muted)
      }
      Button(
        onClick = { finish(DONE) },
        Modifier.weight(1f).height(56.dp),
        enabled = remaining == 0 && day.tasks.isNotEmpty() && !busy,
      ) { Text("Готово", style = MaterialTheme.typography.titleMedium) }
    }
  }

  if (adding) {
    AddExercise(
      onDismiss = { adding = false },
      onAdd = { title, count -> edit({ adding = false }) { app.days.addExtraTask(title, count) } },
      error = error,
    )
  }
}

@Composable
private fun Hero(status: String, done: Int, total: Int) {
  val skipped = status == SKIPPED
  Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
      ProgressRing(
        // A finished day stays full even if a box is unticked afterwards.
        progress = if (status == DONE) 1f else if (total == 0) 0f else done.toFloat() / total,
        size = 112.dp, stroke = 12.dp,
        color = if (skipped) SkippedColor else Accent,
      ) {
        if (status == DONE) {
          Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(48.dp), tint = Accent)
        } else {
          Text("$done/$total", style = MaterialTheme.typography.headlineSmall)
        }
      }
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          when {
            status == DONE -> "Сегодня уже выполнено"
            skipped -> "Сегодня пропущено"
            total == 0 -> "Упражнений нет"
            done == total -> "Всё отмечено"
            else -> "Осталось: ${total - done}"
          },
          style = MaterialTheme.typography.titleLarge,
        )
        Note(
          when {
            status == DONE -> "День засчитан."
            total == 0 -> "Добавьте упражнение в настройках."
            done == total -> "Нажмите «Готово», чтобы закрыть день."
            else -> "Отмечайте упражнения по мере выполнения."
          }
        )
      }
    }
  }
}

@Composable
private fun TaskCard(task: DayTask, onToggle: (Boolean) -> Unit, onRemove: (() -> Unit)?) {
  val background by animateColorAsState(
    if (task.done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    label = "task",
  )
  Surface(shape = MaterialTheme.shapes.medium, color = background) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Row(
        Modifier.weight(1f).toggleable(task.done, role = Role.Checkbox, onValueChange = onToggle)
          .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        val mark = if (task.done) Modifier.background(Accent, CircleShape)
        else Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
        Box(Modifier.size(32.dp).clip(CircleShape).then(mark), contentAlignment = Alignment.Center) {
          if (task.done) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.weight(1f)) {
          Text(
            task.title,
            style = MaterialTheme.typography.titleMedium,
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
          )
          if (task.extra) Note("только на сегодня")
        }
        Text("${task.count}", style = MaterialTheme.typography.headlineMedium, color = if (task.done) Muted else Color.Unspecified)
      }
      if (onRemove != null) {
        IconButton(onClick = onRemove, Modifier.padding(end = 6.dp)) { Icon(Icons.Filled.Close, "Убрать упражнение", tint = Muted) }
      }
    }
  }
}

@Composable
private fun NotesPanel(notes: Notes, open: Boolean, onToggle: () -> Unit) {
  val summary = listOfNotNull(
    notes.weight.takeIf { it.isNotBlank() }?.let { "$it кг" },
    notes.comment.takeIf { it.isNotBlank() }?.lineSequence()?.first(),
  ).joinToString(" · ")
  Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
    Column {
      Row(
        Modifier.fillMaxWidth().toggleable(open, role = Role.Button, onValueChange = { onToggle() }).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Icon(Icons.Filled.EditNote, contentDescription = null, tint = Muted)
        Column(Modifier.weight(1f)) {
          Text("Вес и комментарий", style = MaterialTheme.typography.titleMedium)
          Note(summary.ifEmpty { "необязательно" })
        }
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = Muted)
      }
      if (open) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Field(notes.weight, notes.setWeight, "Вес, кг", Modifier.fillMaxWidth(), keyboard = KeyboardType.Decimal)
          Field(notes.comment, notes.setComment, "Комментарий", Modifier.fillMaxWidth(), minLines = 3)
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddExercise(onDismiss: () -> Unit, onAdd: (String, Int) -> Unit, error: String?) {
  var title by rememberSaveable { mutableStateOf("") }
  var count by rememberSaveable { mutableStateOf("10") }
  var tried by remember { mutableStateOf(false) }
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    Column(
      Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text("Ещё на сегодня", style = MaterialTheme.typography.titleLarge)
      Field(title, { title = it }, "Название упражнения", Modifier.fillMaxWidth())
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Количество", Modifier.weight(1f))
        Stepper(count, { count = it }, "Количество")
      }
      if (tried) error?.let { ErrorText(it) }
      Button(
        onClick = {
          tried = true
          onAdd(title, count.toIntOrNull() ?: 0)
        },
        Modifier.fillMaxWidth().height(52.dp),
      ) { Text("Добавить") }
      Text(
        "Появится только в сегодняшнем списке.",
        Modifier.fillMaxWidth(), color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
      )
    }
  }
}
