package com.dadada.self_monitoring.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.util.Locale

private fun label(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(Locale.ROOT, v)

/** `points` are (date `YYYY-MM-DD`, value), oldest first. */
@Composable
fun LineChart(title: String, points: List<Pair<String, Double>>) {
  Text(title, color = Muted)
  if (points.isEmpty()) {
    Note("Нет данных")
    return
  }
  var min = points.minOf { it.second }
  var max = points.maxOf { it.second }
  if (min == max) {
    min -= 1
    max += 1
  }
  val pad = (max - min) * 0.1
  min -= pad
  max += pad
  Note("макс. ${label(max)}")
  Canvas(Modifier.fillMaxWidth().height(140.dp)) {
    val inset = 4.dp.toPx()
    fun at(i: Int, v: Double) = Offset(
      if (points.size == 1) size.width / 2 else inset + i * (size.width - 2 * inset) / (points.size - 1),
      (inset + (max - v) / (max - min) * (size.height - 2 * inset)).toFloat(),
    )
    drawLine(PendingColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    val path = Path()
    points.forEachIndexed { i, p ->
      val o = at(i, p.second)
      if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
    }
    drawPath(path, ChartColor, style = Stroke(2.dp.toPx()))
    points.forEachIndexed { i, p -> drawCircle(ChartColor, 3.dp.toPx(), at(i, p.second)) }
  }
  Note("мин. ${label(min)}")
  Row(Modifier.fillMaxWidth()) {
    Text(points.first().first.drop(5), Modifier.weight(1f), color = Muted)
    Text(points.last().first.drop(5), color = Muted)
  }
}
