package com.dadada.self_monitoring

import android.app.Application
import android.content.Context
import com.dadada.self_monitoring.data.Days
import com.dadada.self_monitoring.data.Db
import com.dadada.self_monitoring.data.MediaApi
import com.dadada.self_monitoring.data.SERVER_URL
import com.dadada.self_monitoring.data.Server
import com.dadada.self_monitoring.data.SettingsStore
import com.dadada.self_monitoring.data.Sync
import com.dadada.self_monitoring.data.listenForChanges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import java.io.File

/** Everything shared by the screens and the background code of the single process. */
class App : Application() {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val http = OkHttpClient()

  /** The directory of the previous version of the app, so its data carries over. */
  private val storageDir by lazy { File(filesDir, "control-myself").apply { mkdirs() } }
  val settings by lazy { SettingsStore(File(storageDir, "settings.json")) }
  val db by lazy { Db(this, File(storageDir, "control-myself.db").absolutePath) }
  val days by lazy { Days(db, settings::load) }
  private val server by lazy { Server(http) }
  val sync by lazy { Sync(db, settings, server) }
  val media by lazy { MediaApi(settings, server) }
  val uploads by lazy { Uploads(this, scope, media, http) }
  val updater by lazy { Updater(this, scope, http) }
  val galleryLock by lazy { GalleryLock(getSharedPreferences("gallery_lock", MODE_PRIVATE)) }

  /** Bumped whenever stored data changes, so open screens reload. */
  val revision = MutableStateFlow(0)
  val mediaChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

  fun dataChanged() {
    revision.update { it + 1 }
    scope.launch { ExerciseReminder.refresh(this@App) }
  }

  /** After an edit made here: update the screens and the notification, then send it. */
  fun localChange() {
    dataChanged()
    scope.launch { runCatching { syncNow() } }
  }

  /** Throws `ServerError`. Returns false when not logged in. */
  fun syncNow(): Boolean {
    val ran = sync.run()
    if (ran) {
      revision.update { it + 1 }
      ExerciseReminder.refresh(this)
    }
    return ran
  }

  /** Live updates and a periodic sync; runs only while the app is on screen. */
  suspend fun stayInSync(): Unit = coroutineScope {
    val token = settings.load().syncToken
    if (token.isEmpty()) return@coroutineScope
    launch(Dispatchers.IO) {
      while (true) {
        runInterruptible { runCatching { syncNow() } }
        delay(5 * 60_000L)
      }
    }
    launch(Dispatchers.IO) {
      listenForChanges(http, SERVER_URL, token) { kind ->
        if (kind == "days" || kind == "all") runCatching { syncNow() }
        if (kind == "media" || kind == "all") mediaChanged.tryEmit(Unit)
        if (kind.startsWith("release:")) updater.announced(kind.removePrefix("release:"))
      }
    }
  }
}

val Context.app: App get() = applicationContext as App
