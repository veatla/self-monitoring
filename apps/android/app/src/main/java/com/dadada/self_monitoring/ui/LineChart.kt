package com.dadada.self_monitoring.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun label(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(Locale.ROOT, v)

private fun shortDate(date: String): String =
  DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru-RU")).format(LocalDate.parse(date))

/** `points` are (date `YYYY-MM-DD`, value), oldest first. */
@Composable
fun LineChart(title: String, points: List<Pair<String, Double>>) {
  if (points.isEmpty()) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Note("Нет данных")
    return
  }
  val lowest = points.minOf { it.second }
  val highest = points.maxOf { it.second }
  var min = lowest
  var max = highest
  if (min == max) {
    min -= 1
    max += 1
  }
  val pad = (max - min) * 0.1
  min -= pad
  max += pad

  Row(verticalAlignment = Alignment.Bottom) {
    Column(Modifier.weight(1f)) {
      Note(title)
      Text(label(points.last().second), style = MaterialTheme.typography.headlineMedium)
    }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Note("макс. ${label(highest)}")
      Note("мин. ${label(lowest)}")
    }
  }
  Canvas(Modifier.fillMaxWidth().height(130.dp)) {
    val inset = 5.dp.toPx()
    fun at(i: Int, v: Double) = Offset(
      if (points.size == 1) size.width / 2 else inset + i * (size.width - 2 * inset) / (points.size - 1),
      (inset + (max - v) / (max - min) * (size.height - 2 * inset)).toFloat(),
    )
    val line = Path()
    points.forEachIndexed { i, p ->
      val o = at(i, p.second)
      if (i == 0) line.moveTo(o.x, o.y) else line.lineTo(o.x, o.y)
    }
    if (points.size > 1) {
      val area = Path().apply {
        addPath(line)
        lineTo(at(points.lastIndex, points.last().second).x, size.height)
        lineTo(at(0, points.first().second).x, size.height)
        close()
      }
      drawPath(area, Brush.verticalGradient(listOf(ChartColor.copy(alpha = 0.3f), Color.Transparent)))
      drawPath(line, ChartColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawCircle(ChartColor, 5.dp.toPx(), at(points.lastIndex, points.last().second))
  }
  Row(Modifier.fillMaxWidth()) {
    Note(shortDate(points.first().first), Modifier.weight(1f))
    Note(shortDate(points.last().first))
  }
}
