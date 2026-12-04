package com.dadada.self_monitoring.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A failure with a message meant for the user. */
class ServerError(message: String) : Exception(message)

/** Server address without a trailing slash; a pasted endpoint is reduced to its base. */
fun baseUrl(url: String): String {
  var base = url.trim().trimEnd('/')
  for (suffix in listOf("/api/sync", "/api/login", "/api/register", "/api")) {
    if (base.endsWith(suffix)) {
      base = base.removeSuffix(suffix)
      break
    }
  }
  return base
}

fun describeStatus(code: Int, retryAfter: String?): String = when (code) {
  401 -> "Неверный логин, пароль или токен"
  409 -> "Такой пользователь уже существует"
  403 -> "Регистрация на сервере отключена"
  404 -> "Файл не найден на сервере"
  429 -> retryAfter?.toLongOrNull()
    ?.let { "Слишком много неудачных попыток входа, подождите ${(it + 59) / 60} мин." }
    ?: "Слишком много неудачных попыток входа, попробуйте позже"
  502 -> "Хранилище медиа не удалило файл, попробуйте ещё раз"
  503 -> "На сервере не настроено хранилище медиа (B2)"
  else -> "Сервер ответил кодом $code"
}

/** Reads a server answer, turning a malformed one into a [ServerError]. */
fun <T> parseResponse(text: String, read: (JSONObject) -> T): T = try {
  read(JSONObject(text))
} catch (e: JSONException) {
  throw ServerError("Сервер прислал непонятный ответ: ${e.message}")
}

/** JSON over HTTP to the sync server (see `server/`). Blocking: call off the main thread. */
class Server(private val http: OkHttpClient, val url: String = SERVER_URL) {
  fun post(path: String, body: JSONObject, token: String? = null, timeoutSec: Long = 30): String {
    val request = Request.Builder()
      .url("${baseUrl(url)}/api/$path")
      .post(body.toString().toRequestBody("application/json".toMediaType()))
      .apply { if (token != null) header("Authorization", "Bearer $token") }
      .build()
    try {
      val client = http.newBuilder().callTimeout(timeoutSec, TimeUnit.SECONDS).build()
      client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw ServerError(describeStatus(response.code, response.header("retry-after")))
        return response.body.string()
      }
    } catch (e: IOException) {
      throw ServerError("Нет связи с сервером: ${e.message ?: e.javaClass.simpleName}")
    }
  }
}
