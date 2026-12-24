package com.dadada.self_monitoring

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.dadada.self_monitoring.data.LATEST_RELEASE_URL
import com.dadada.self_monitoring.data.isNewer
import com.dadada.self_monitoring.data.newerRelease
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Looks for a newer APK in GitHub Releases, when the process starts and when the server
 * announces a release, and downloads it.
 * Android itself checks the signature and asks the user to confirm the install.
 */
class Updater(private val context: Context, private val scope: CoroutineScope, private val http: OkHttpClient) {
  /** A downloaded and verified APK waiting to be installed. */
  val apk = MutableStateFlow<File?>(null)

  /** The installer is offered once per version, so declining it is not asked again at once. */
  var offered = false

  private var started = false
  private var job: Job? = null

  @Volatile
  private var downloaded: String? = null

  private val installed: String
    get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

  /** The check at start. */
  fun start() {
    if (started) return
    started = true
    check()
  }

  /** The server says [version] is out. */
  fun announced(version: String) {
    if (isNewer(version, downloaded ?: installed)) check()
  }

  @Synchronized
  private fun check() {
    // A debug build has another signing key and cannot be updated with a release APK.
    if (job?.isActive == true || context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return
    job = scope.launch {
      try {
        val (version, file) = download() ?: return@launch
        downloaded = version
        offered = false
        apk.value = file
      } catch (e: IOException) {
        Log.w("Updater", "update failed", e)
      }
    }
  }

  private fun download(): Pair<String, File>? {
    val dir = File(context.cacheDir, "update")
    val release = newerRelease(get(LATEST_RELEASE_URL) { it.string() }, downloaded ?: installed) ?: return null

    dir.mkdirs()
    val file = File(dir, "control-myself-${release.version}.apk")
    val digest = MessageDigest.getInstance("SHA-256")
    get(release.url) { body ->
      body.byteStream().use { input ->
        file.outputStream().use { output ->
          val buffer = ByteArray(64 * 1024)
          while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
          }
        }
      }
    }
    if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
      file.delete()
      throw IOException("checksum mismatch")
    }
    // Drops whatever earlier updates left behind.
    dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
    return release.version to file
  }

  private fun <T> get(url: String, read: (okhttp3.ResponseBody) -> T): T {
    // GitHub refuses requests without a User-Agent.
    val request = Request.Builder().url(url).header("User-Agent", "control-myself").build()
    return http.newCall(request).execute().use { response ->
      if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
      read(response.body)
    }
  }

  fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

  /** The system screen where the user allows this app to install updates. */
  fun permissionIntent(): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

  fun installIntent(file: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return Intent(Intent.ACTION_VIEW)
      .setDataAndType(uri, "application/vnd.android.package-archive")
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
}
