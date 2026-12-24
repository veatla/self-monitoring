package com.dadada.self_monitoring.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Shown when an update is ready but the app may not install packages yet. */
@Composable
fun UpdatePermissionDialog(onAllow: () -> Unit, onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Доступно обновление") },
    text = { Text("Чтобы установить его, разрешите приложению установку обновлений.") },
    confirmButton = { TextButton(onClick = onAllow) { Text("Разрешить") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Позже") } },
  )
}
