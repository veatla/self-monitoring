package com.dadada.self_monitoring.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A ring filled clockwise from the top; `content` sits in the middle. */
@Composable
fun ProgressRing(
  progress: Float,
  size: Dp,
  stroke: Dp,
  modifier: Modifier = Modifier,
  color: Color = Accent,
  content: @Composable BoxScope.() -> Unit = {},
) {
  val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "ring")
  val track = MaterialTheme.colorScheme.surfaceVariant
  Box(modifier.size(size), contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxSize()) {
      val width = stroke.toPx()
      val arc = Size(this.size.width - width, this.size.height - width)
      val corner = Offset(width / 2, width / 2)
      drawArc(track, 0f, 360f, false, corner, arc, style = Stroke(width))
      if (shown > 0f) drawArc(color, -90f, 360f * shown, false, corner, arc, style = Stroke(width, cap = StrokeCap.Round))
    }
    content()
  }
}

/** A number with minus and plus buttons; it can also be typed. */
@Composable
fun Stepper(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, step: Int = 1, min: Int = 1) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    FilledTonalIconButton(
      onClick = { onChange(((value.toIntOrNull() ?: min) - step).coerceAtLeast(min).toString()) },
      Modifier.size(36.dp), colors = colors,
    ) { Icon(Icons.Filled.Remove, "$label: меньше", Modifier.size(18.dp)) }
    BasicTextField(
      value, { text -> onChange(text.filter(Char::isDigit).take(6)) },
      Modifier.width(52.dp).semantics { contentDescription = label },
      singleLine = true,
      textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    )
    FilledTonalIconButton(
      onClick = { onChange(((value.toIntOrNull() ?: 0) + step).coerceAtLeast(min).toString()) },
      Modifier.size(36.dp), colors = colors,
    ) { Icon(Icons.Filled.Add, "$label: больше", Modifier.size(18.dp)) }
  }
}

/** A filled input without the outline and underline of the stock fields. */
@Composable
fun Field(
  value: String,
  onChange: (String) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  minLines: Int = 1,
  keyboard: KeyboardType = KeyboardType.Text,
) {
  TextField(
    value, onChange, modifier,
    label = { Text(label) },
    singleLine = minLines == 1,
    minLines = minLines,
    shape = MaterialTheme.shapes.small,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    colors = TextFieldDefaults.colors(
      focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
      unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
      focusedIndicatorColor = Color.Transparent,
      unfocusedIndicatorColor = Color.Transparent,
    ),
  )
}
