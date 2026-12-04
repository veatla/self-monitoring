package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Background = Color(0xFF09090B)
private val CardColor = Color(0xFF18181B)
private val Secondary = Color(0xFF27272A)
private val Foreground = Color(0xFFFAFAFA)
val Muted = Color(0xFF9F9FA9)
val DoneColor = Color(0xFF047857)
val SkippedColor = Color(0xFFB45309)
val PendingColor = Secondary
val ChartColor = Color(0xFF3B82F6)

private val Colors = darkColorScheme(
  primary = Color(0xFF2B4ACB),
  onPrimary = Color(0xFFEFF6FF),
  secondary = Foreground,
  onSecondary = Background,
  secondaryContainer = Secondary,
  onSecondaryContainer = Foreground,
  background = Background,
  onBackground = Foreground,
  surface = Background,
  onSurface = Foreground,
  surfaceVariant = Secondary,
  onSurfaceVariant = Muted,
  surfaceContainerLowest = Background,
  surfaceContainerLow = CardColor,
  surfaceContainer = CardColor,
  surfaceContainerHigh = CardColor,
  surfaceContainerHighest = Secondary,
  error = Color(0xFFFF6467),
  outline = Color(0xFF52525C),
  outlineVariant = Secondary,
)

/** Dark only. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = Colors) {
    Surface(color = Background, content = content)
  }
}

@Composable
fun Section(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardColor)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
      content()
    }
  }
}

@Composable
fun Note(text: String) = Text(text, color = Muted, style = MaterialTheme.typography.bodySmall)

@Composable
fun ErrorText(text: String) = Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
