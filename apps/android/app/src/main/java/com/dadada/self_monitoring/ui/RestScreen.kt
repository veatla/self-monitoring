package com.dadada.self_monitoring.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun RestScreen(secondsLeft: Long, onClose: () -> Unit) {
  // The countdown starts at the full duration, which gives the ring its scale.
  val total = remember { secondsLeft.coerceAtLeast(1) }
  // A slow pulse to rest the gaze on, about the pace of calm breathing.
  val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
    0.82f, 1f, infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "scale",
  )
  Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
  ) {
    Text("Отдохни глазами", style = MaterialTheme.typography.headlineMedium)
    ProgressRing(secondsLeft.toFloat() / total, size = 280.dp, stroke = 10.dp) {
      Box(
        Modifier.size(224.dp)
          .graphicsLayer {
            scaleX = pulse
            scaleY = pulse
          }
          .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
      )
      Text("$secondsLeft", style = MaterialTheme.typography.displayLarge)
    }
    Text("Посмотри вдаль", color = Muted, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    OutlinedButton(onClick = onClose) { Text("Закрыть") }
  }
}
