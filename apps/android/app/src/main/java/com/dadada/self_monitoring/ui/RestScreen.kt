package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun RestScreen(secondsLeft: Long, onClose: () -> Unit) {
  Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
  ) {
    Text("Отдохни глазами", style = MaterialTheme.typography.headlineMedium)
    Text("Посмотри вдаль", color = Muted, textAlign = TextAlign.Center)
    Text("$secondsLeft", style = MaterialTheme.typography.displayLarge)
    TextButton(onClick = onClose) { Text("Закрыть") }
  }
}
