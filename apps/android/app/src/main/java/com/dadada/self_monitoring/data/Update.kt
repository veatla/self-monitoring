package com.dadada.self_monitoring.data

import org.json.JSONException
import org.json.JSONObject

const val LATEST_RELEASE_URL = "https://api.github.com/repos/veatla/self-monitoring/releases/latest"

data class Release(val version: String, val url: String, val sha256: String)

private fun versionParts(version: String): List<Int>? =
  version.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }

/** Compares dotted versions; a missing part counts as zero, an unreadable one is never newer. */
fun isNewer(candidate: String, current: String): Boolean {
  val a = versionParts(candidate) ?: return false
  val b = versionParts(current) ?: return false
  for (i in 0 until maxOf(a.size, b.size)) {
    val diff = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
    if (diff != 0) return diff > 0
  }
  return false
}

/** GitHub's "latest release" answer: its APK if it is newer than [current] and has a digest. */
fun newerRelease(json: String, current: String): Release? = try {
  val release = JSONObject(json)
  val tag = release.getString("tag_name")
  val assets = release.getJSONArray("assets")
  (0 until assets.length()).map { assets.getJSONObject(it) }
    .find { it.getString("name").endsWith(".apk") && it.optString("digest").startsWith("sha256:") }
    ?.takeIf { isNewer(tag, current) }
    ?.let {
      Release(
        tag.removePrefix("v"),
        it.getString("browser_download_url"),
        it.getString("digest").removePrefix("sha256:").lowercase(),
      )
    }
} catch (e: JSONException) {
  null
}
