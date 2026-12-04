package com.dadada.self_monitoring

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.system.Os
import android.view.View
import android.webkit.WebView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

class MainActivity : TauriActivity() {
  private val requestNotifications =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

  private val requestSteps =
    registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
      // Each metric is optional, so any granted permission is enough to start reading.
      if (granted.isNotEmpty()) syncInBackground(force = true)
    }

  private var webView: WebView? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    // The Rust side reads this to open the same database as the background code.
    Os.setenv("CONTROL_MYSELF_DIR", NativeBridge.dataDir(this), true)
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    keepContentOutOfSystemBars()

    Notifications.ensureChannels(this)
    askForPermissionsOnce()
    Scheduler.scheduleAll(this)
  }

  /** Without this the web view is white until the page and its CSS have loaded. */
  override fun onWebViewCreate(webView: WebView) {
    this.webView = webView
    webView.setBackgroundColor(Color.parseColor("#09090B"))
  }

  override fun onResume() {
    super.onResume()
    NativeBridge.setForeground(true)
    syncInBackground()
  }

  override fun onPause() {
    super.onPause()
    NativeBridge.setForeground(false)
    // Settings may have changed reminder times while the app was open.
    Scheduler.scheduleAll(this)
  }

  /**
   * Edge-to-edge draws the page under the status bar, the camera cutout and the
   * navigation bar, which hides the top buttons. Pad the content by those insets
   * (and by the keyboard) and paint the padding in the app background color.
   */
  private fun keepContentOutOfSystemBars() {
    val content = findViewById<View>(android.R.id.content)
    content.setBackgroundColor(Color.parseColor("#09090B"))
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
      val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or
          WindowInsetsCompat.Type.displayCutout() or
          WindowInsetsCompat.Type.ime()
      )
      view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
      // The page hides its bottom bar while the keyboard is up. Focus alone cannot tell:
      // "back" closes the keyboard but leaves the focus in the field.
      val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
      webView?.evaluateJavascript("window.__kb=$keyboard;window.dispatchEvent(new Event('kbchange'))", null)
      WindowInsetsCompat.CONSUMED
    }
    // Dark background, so the status bar icons must be light.
    WindowCompat.getInsetsController(window, content).isAppearanceLightStatusBars = false
    ViewCompat.requestApplyInsets(content)
  }

  /** Steps from Health Connect first, then a normal sync so other devices see them. */
  private fun syncInBackground(force: Boolean = false) {
    thread {
      runBlocking {
        StepsReader.syncRecentSteps(this@MainActivity)
        HealthReader.syncRecent(this@MainActivity, force = force)
      }
      NativeBridge.runSync(NativeBridge.dataDir(this))
    }
  }

  private fun askForPermissionsOnce() {
    val prefs = getSharedPreferences("permissions", MODE_PRIVATE)
    if (prefs.getBoolean("asked", false)) {
      // Updated installs already asked for steps; ask once more for the health metrics.
      if (!prefs.getBoolean("asked_health", false)) {
        prefs.edit().putBoolean("asked_health", true).apply()
        if (StepsReader.isAvailable(this)) requestSteps.launch(StepsReader.PERMISSIONS + HealthReader.PERMISSIONS)
      }
      return
    }
    prefs.edit().putBoolean("asked", true).putBoolean("asked_health", true).apply()

    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (StepsReader.isAvailable(this)) {
      requestSteps.launch(StepsReader.PERMISSIONS + HealthReader.PERMISSIONS)
    }
  }
}
