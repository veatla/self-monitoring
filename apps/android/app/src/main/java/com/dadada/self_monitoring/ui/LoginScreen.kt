package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dadada.self_monitoring.App
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(app: App, savedUsername: String) {
  var username by rememberSaveable { mutableStateOf(savedUsername) }
  var password by remember { mutableStateOf("") }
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
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Section("Вход") {
      OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("Логин") }, singleLine = true)
      OutlinedTextField(
        password, { password = it }, Modifier.fillMaxWidth(),
        label = { Text("Пароль (от 8 символов)") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      )
      error?.let { ErrorText(it) }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { submit(false) }, enabled = !busy) { Text("Войти") }
        FilledTonalButton(onClick = { submit(true) }, enabled = !busy) { Text("Зарегистрироваться") }
      }
    }
    Note("Напоминания об упражнениях работают и без входа, вход нужен для приложения и синхронизации.")
  }
}
