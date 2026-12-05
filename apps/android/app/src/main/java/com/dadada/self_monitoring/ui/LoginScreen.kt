package com.dadada.self_monitoring.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(app: App, savedUsername: String) {
  var username by rememberSaveable { mutableStateOf(savedUsername) }
  var password by remember { mutableStateOf("") }
  var visible by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  fun submit(register: Boolean) {
    busy = true
    error = null
    scope.launch {
      error = attempt { app.sync.authenticate(username, password, register) }
      busy = false
      if (error == null) app.localChange()
    }
  }

  Column(
    Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
  ) {
    Box(Modifier.size(88.dp).background(Accent, CircleShape), contentAlignment = Alignment.Center) {
      Icon(Icons.Filled.FitnessCenter, contentDescription = null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
    Text("Вход", style = MaterialTheme.typography.headlineLarge)
    Field(username, { username = it }, "Логин", Modifier.fillMaxWidth())
    TextField(
      password, { password = it }, Modifier.fillMaxWidth(),
      label = { Text("Пароль (от 8 символов)") }, singleLine = true,
      shape = MaterialTheme.shapes.small,
      visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      trailingIcon = {
        IconButton(onClick = { visible = !visible }) {
          Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (visible) "Скрыть пароль" else "Показать пароль")
        }
      },
      colors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
      ),
    )
    error?.let { ErrorText(it) }
    Button(onClick = { submit(false) }, Modifier.fillMaxWidth().height(56.dp), enabled = !busy) {
      if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("Войти", style = MaterialTheme.typography.titleMedium)
    }
    TextButton(onClick = { submit(true) }, enabled = !busy) { Text("Зарегистрироваться") }
    Text(
      "Напоминания об упражнениях работают и без входа, вход нужен для приложения и синхронизации.",
      color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
    )
  }
}
