package com.dadada.self_monitoring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A night-green background with one loud lime accent: lime always means "done" or "do it".
private val Background = Color(0xFF0C100E)
private val Panel = Color(0xFF161C19)
private val Raised = Color(0xFF222B26)
private val Foreground = Color(0xFFF0F5F1)
val Muted = Color(0xFF93A199)
val Accent = Color(0xFFC4F25C)
private val OnAccent = Color(0xFF14210A)
val DoneColor = Accent
val SkippedColor = Color(0xFFFFB454)
val PendingColor = Raised
val ChartColor = Color(0xFF6FE0C2)

private val Colors = darkColorScheme(
  primary = Accent,
  onPrimary = OnAccent,
  primaryContainer = Color(0xFF2C3D16),
  onPrimaryContainer = Color(0xFFDDFB9C),
  secondary = Accent,
  onSecondary = OnAccent,
  secondaryContainer = Color(0xFF2C3D16),
  onSecondaryContainer = Color(0xFFDDFB9C),
  tertiary = SkippedColor,
  onTertiary = Color(0xFF2B1A00),
  background = Background,
  onBackground = Foreground,
  surface = Background,
  onSurface = Foreground,
  surfaceVariant = Raised,
  onSurfaceVariant = Muted,
  surfaceContainerLowest = Background,
  surfaceContainerLow = Panel,
  surfaceContainer = Panel,
  surfaceContainerHigh = Panel,
  surfaceContainerHighest = Raised,
  error = Color(0xFFFF7A70),
  onError = Color(0xFF330400),
  outline = Color(0xFF46544C),
  outlineVariant = Raised,
)

private val Type = Typography().run {
  copy(
    displayLarge = displayLarge.copy(fontWeight = FontWeight.Bold),
    displaySmall = displaySmall.copy(fontWeight = FontWeight.Bold),
    headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
  )
}

private val Corners = Shapes(
  extraSmall = RoundedCornerShape(14.dp),
  small = RoundedCornerShape(14.dp),
  medium = RoundedCornerShape(20.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

/** Dark only. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = Colors, typography = Type, shapes = Corners) {
    Surface(color = Background, content = content)
  }
}

/** The big title every screen starts with, with an optional line above it. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, overline: String? = null) {
  Column(modifier.padding(top = 12.dp, bottom = 4.dp)) {
    if (overline != null) Text(overline, color = Muted, style = MaterialTheme.typography.labelLarge)
    Text(title, style = MaterialTheme.typography.headlineLarge)
  }
}

/** A rounded block of related content with an optional heading inside. */
@Composable
fun Panel(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
      content()
    }
  }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
  Text(text, modifier, color = Muted, style = MaterialTheme.typography.bodySmall)

@Composable
fun ErrorText(text: String) = Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
