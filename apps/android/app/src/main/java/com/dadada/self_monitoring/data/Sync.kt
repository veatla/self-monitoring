package com.dadada.self_monitoring.data

import org.json.JSONArray
import org.json.JSONObject

private const val CURSOR_KEY = "sync_cursor"

/** Pushes dirty documents and pulls everything newer than the cursor. */
class Sync(private val db: Db, private val settings: SettingsStore, private val server: Server) {
  /** Returns false when not logged in. Rounds are serialized. */
  @Synchronized
  fun run(): Boolean {
    val token = settings.load().syncToken
    if (token.isEmpty()) return false

    val days = db.dirtyDays()
    val steps = db.dirtySteps()
    val health = db.dirtyHealth()
    val request = JSONObject()
      .put("cursor", db.getMeta(CURSOR_KEY)?.toLongOrNull() ?: 0L)
      .put("days", JSONArray(days.map { it.toJson() }))
      .put("steps", JSONArray(steps.map { it.toJson() }))
      .put("health", JSONArray(health.map { it.toJson() }))

    parseResponse(server.post("sync", request, token)) { response ->
      days.forEach { db.markClean("days", it.date, it.updatedAt) }
      steps.forEach { db.markClean("steps", it.date, it.updatedAt) }
      health.forEach { db.markClean("health", it.date, it.updatedAt) }
      response.getJSONArray("days").objects().forEach { db.applyRemoteDay(DayRecord.fromJson(it)) }
      response.getJSONArray("steps").objects().forEach { db.applyRemoteSteps(StepsRecord.fromJson(it)) }
      // Absent in answers from servers that predate health metrics.
      response.optJSONArray("health")?.objects()?.forEach { db.applyRemoteHealth(HealthRecord.fromJson(it)) }
      db.setMeta(CURSOR_KEY, response.getLong("cursor").toString())
    }
    return true
  }

  /** Logs in or registers and stores the token. */
  fun authenticate(username: String, password: String, register: Boolean) {
    if (username.isBlank() || password.isEmpty()) throw ServerError("Заполните логин и пароль")
    val body = JSONObject().put("username", username.trim()).put("password", password)
    val answer = server.post(if (register) "register" else "login", body, timeoutSec = 15)
    val token = parseResponse(answer) { it.getString("token") }
    synchronized(this) {
      db.setMeta(CURSOR_KEY, "0")
      settings.update { it.copy(syncUsername = username.trim(), syncToken = token) }
    }
  }

  /** Forgets the token and asks the server to revoke it. Blocking. */
  fun logout() {
    val token = settings.load().syncToken
    settings.update { it.copy(syncToken = "") }
    if (token.isEmpty()) return
    // Best effort: logging out works offline too.
    try {
      server.post("logout", JSONObject(), token, timeoutSec = 5)
    } catch (_: ServerError) {
    }
  }
}
