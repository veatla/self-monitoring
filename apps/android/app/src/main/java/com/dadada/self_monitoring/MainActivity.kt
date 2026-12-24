package com.dadada.self_monitoring

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dadada.self_monitoring.ui.AppTheme
import com.dadada.self_monitoring.ui.Root
import com.dadada.self_monitoring.ui.UpdatePermissionDialog
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

// A FragmentActivity because the fingerprint prompt needs one.
class MainActivity : FragmentActivity() {
  private var askingToInstall by mutableStateOf(false)

  private val requestHealth =
    registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
      // Each metric is optional, so any granted permission is enough to start reading.
      if (granted.isNotEmpty()) readHealth(force = true)
    }

  private val requestNotifications =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) {
      refreshBackground()
      askForHealthOnce()
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    val bars = SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(bars, bars)
    super.onCreate(savedInstanceState)
    Notifications.ensureChannels(this)
    askForPermissionsOnce()

    // Live sync only while on screen; restarted when the account changes.
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        app.revision.map { app.settings.load().syncToken }.distinctUntilChanged().collectLatest { app.stayInSync() }
      }
    }
    app.updater.start()
    // Only while on screen: Android does not let a background app open the installer.
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.RESUMED) {
        app.updater.apk.filterNotNull().collect(::offerUpdate)
      }
    }
    setContent {
      AppTheme {
        Root(app)
        if (askingToInstall) {
          UpdatePermissionDialog(
            onAllow = {
              askingToInstall = false
              startActivity(app.updater.permissionIntent())
            },
            onDismiss = {
              askingToInstall = false
              app.updater.offered = true
            },
          )
        }
      }
    }
  }

  private fun offerUpdate(apk: File) {
    if (app.updater.offered) return
    // Installing restarts the app, which would drop the queued uploads.
    if (app.uploads.items.value.any { it.error == null }) return
    if (!app.updater.canInstall()) {
      askingToInstall = true
      return
    }
    app.updater.offered = true
    startActivity(app.updater.installIntent(apk))
  }

  override fun onResume() {
    super.onResume()
    refreshBackground()
    readHealth()
    // The day may have changed while the app was away.
    app.dataChanged()
  }

  override fun onStop() {
    super.onStop()
    if (!isChangingConfigurations) app.galleryLock.appHidden()
  }

  private fun refreshBackground() {
    Scheduler.scheduleAll(this)
    ExerciseReminder.refresh(this)
    EyeRestService.apply(this)
  }

  /** Steps and health metrics from Health Connect, then a sync so other devices see them. */
  private fun readHealth(force: Boolean = false) {
    val app = app
    app.scope.launch {
      StepsReader.syncRecentSteps(app)
      HealthReader.syncRecent(app, force = force)
      app.dataChanged()
      runCatching { app.syncNow() }
    }
  }

  private fun askForPermissionsOnce() {
    val prefs = getSharedPreferences("permissions", MODE_PRIVATE)
    if (prefs.getBoolean("asked", false)) return askForHealthOnce()
    prefs.edit().putBoolean("asked", true).apply()
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      askForHealthOnce()
    }
  }

  private fun askForHealthOnce() {
    val prefs = getSharedPreferences("permissions", MODE_PRIVATE)
    if (prefs.getBoolean("asked_health", false) || !StepsReader.isAvailable(this)) return
    prefs.edit().putBoolean("asked_health", true).apply()
    requestHealth.launch(StepsReader.PERMISSIONS + HealthReader.PERMISSIONS)
  }
}
