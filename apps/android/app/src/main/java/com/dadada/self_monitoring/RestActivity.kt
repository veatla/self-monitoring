package com.dadada.self_monitoring

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dadada.self_monitoring.ui.AppTheme
import com.dadada.self_monitoring.ui.RestScreen
import kotlinx.coroutines.delay

/** Full-screen countdown of the eye rest. */
class RestActivity : ComponentActivity() {
  private var endsAt = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    val bars = SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(bars, bars)
    super.onCreate(savedInstanceState)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    Notifications.cancel(this, Notifications.ID_REST)
    val duration = app.settings.load().breakDurationSec.coerceAtLeast(5) * 1000L
    endsAt = savedInstanceState?.getLong("ends") ?: (SystemClock.elapsedRealtime() + duration)
    setContent {
      AppTheme {
        var left by remember { mutableLongStateOf(endsAt - SystemClock.elapsedRealtime()) }
        LaunchedEffect(Unit) {
          while (left > 0) {
            delay(200)
            left = endsAt - SystemClock.elapsedRealtime()
          }
          EyeRestService.rested(this@RestActivity)
          finish()
        }
        RestScreen(secondsLeft = (left.coerceAtLeast(0) + 999) / 1000, onClose = ::finish)
      }
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putLong("ends", endsAt)
  }
}
