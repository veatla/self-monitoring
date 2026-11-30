package com.dadada.self_monitoring

import android.content.Context
import java.io.File

/**
 * JNI bridge to the Rust library (see src-tauri/src/android_bridge.rs). All day,
 * sync and steps logic lives in Rust; Kotlin only schedules and shows things.
 */
object NativeBridge {
  init {
    System.loadLibrary("self_monitoring_lib")
  }

  /** Directory shared by the app and the background code (DB and settings.json). */
  fun dataDir(context: Context): String =
    File(context.filesDir, "control-myself").apply { mkdirs() }.absolutePath

  /** "done" or "skip". Returns "" on success, otherwise an error message. */
  @JvmStatic external fun applyAction(dir: String, action: String): String

  @JvmStatic external fun saveSteps(dir: String, date: String, steps: Long)

  /** Tells Rust whether the app is on screen (background network activity is paused otherwise). */
  @JvmStatic external fun setForeground(foreground: Boolean)

  /** One day of Health Connect metrics as a JSON object (see HealthReader). */
  @JvmStatic external fun saveHealth(dir: String, date: String, json: String)

  /** Stores a small key/value (for example the steps status shown in the app). */
  @JvmStatic external fun setMeta(dir: String, key: String, value: String)

  @JvmStatic external fun isDayOpen(dir: String): Boolean

  /** Text like "Приседания: 15, Отжимания: 10" for tasks not done yet. */
  @JvmStatic external fun pendingSummary(dir: String): String

  /** "" when synced, "NOT_CONFIGURED" without a server, otherwise an error message. */
  @JvmStatic external fun runSync(dir: String): String

  /** "10:00,18:00;22:00": reminder times, then the report time. */
  @JvmStatic external fun schedule(dir: String): String

  /** "notification", "ringtone", "alarm" or "silent". */
  @JvmStatic external fun reminderSound(dir: String): String

  const val NOT_CONFIGURED = "NOT_CONFIGURED"
}
