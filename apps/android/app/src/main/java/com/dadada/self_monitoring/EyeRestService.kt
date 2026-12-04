package com.dadada.self_monitoring

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Foreground service that reminds to rest the eyes after continuous screen use. */
class EyeRestService : Service() {
  private val timer = EyeRestTimer()
  private val handler = Handler(Looper.getMainLooper())
  private val due = Runnable { announce() }

  private val screen = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      val now = SystemClock.elapsedRealtime()
      if (intent.action == Intent.ACTION_SCREEN_OFF) {
        timer.screenOff(now)
        Notifications.cancel(context, Notifications.ID_REST)
      } else {
        timer.screenOn(now, restMs())
      }
      plan()
    }
  }

  private fun intervalMs() = app.settings.load().breakIntervalMin.coerceAtLeast(1) * 60_000L
  private fun restMs() = app.settings.load().breakDurationSec.coerceAtLeast(5) * 1000L

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    Notifications.ensureChannels(this)
    val notification = NotificationCompat.Builder(this, Notifications.CHANNEL_REST_TIMER)
      .setSmallIcon(android.R.drawable.ic_menu_view)
      .setContentTitle("Отдых для глаз включён")
      .setContentIntent(Notifications.openApp(this))
      .setOngoing(true)
      .build()
    val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
    ServiceCompat.startForeground(this, Notifications.ID_REST_TIMER, notification, type)
    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_SCREEN_OFF)
    }
    ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    if (getSystemService(PowerManager::class.java).isInteractive) timer.screenOn(SystemClock.elapsedRealtime(), restMs())
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val now = SystemClock.elapsedRealtime()
    when (intent?.action) {
      ACTION_SNOOZE -> {
        timer.snooze(now, intervalMs(), SNOOZE_MS)
        Notifications.cancel(this, Notifications.ID_REST)
      }
      ACTION_RESTED -> {
        timer.reset(now)
        Notifications.cancel(this, Notifications.ID_REST)
      }
    }
    plan()
    return START_STICKY
  }

  override fun onDestroy() {
    handler.removeCallbacks(due)
    unregisterReceiver(screen)
    Notifications.cancel(this, Notifications.ID_REST)
    super.onDestroy()
  }

  private fun plan() {
    handler.removeCallbacks(due)
    timer.remaining(SystemClock.elapsedRealtime(), intervalMs())?.let { handler.postDelayed(due, it) }
  }

  private fun announce() {
    val now = SystemClock.elapsedRealtime()
    // The handler clock stops in deep sleep, so check again before announcing.
    if (timer.remaining(now, intervalMs()) != 0L) return plan()
    val start = PendingIntent.getActivity(
      this, 10, Intent(this, RestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val snooze = PendingIntent.getService(
      this, 11, Intent(this, EyeRestService::class.java).setAction(ACTION_SNOOZE),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val notification = NotificationCompat.Builder(this, Notifications.CHANNEL_REST)
      .setSmallIcon(android.R.drawable.ic_menu_view)
      .setContentTitle("Отдохни глазами")
      .setContentText("Посмотри вдаль ${restMs() / 1000} с")
      .setContentIntent(start)
      .setAutoCancel(true)
      .addAction(0, "Начать отдых", start)
      .addAction(0, "Через 5 минут", snooze)
      .build()
    Notifications.post(this, Notifications.ID_REST, notification)
    timer.reset(now)
    plan()
  }

  companion object {
    private const val ACTION_SNOOZE = "com.dadada.self_monitoring.REST_SNOOZE"
    private const val ACTION_RESTED = "com.dadada.self_monitoring.RESTED"
    private const val SNOOZE_MS = 5 * 60_000L

    private fun start(context: Context, action: String?) {
      try {
        ContextCompat.startForegroundService(context, Intent(context, EyeRestService::class.java).setAction(action))
      } catch (e: IllegalStateException) {
        // Android refuses to start it from the background; opening the app starts it.
        Log.w("ControlMyself", "eye rest service not started", e)
      }
    }

    /** Starts, re-reads the settings of, or stops the service. */
    fun apply(context: Context) {
      if (context.app.settings.load().eyesBreakEnabled) start(context, null)
      else context.stopService(Intent(context, EyeRestService::class.java))
    }

    fun rested(context: Context) {
      if (context.app.settings.load().eyesBreakEnabled) start(context, ACTION_RESTED)
    }
  }
}
