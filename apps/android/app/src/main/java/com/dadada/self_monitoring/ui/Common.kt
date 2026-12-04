package com.dadada.self_monitoring.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.data.ServerError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A value read from storage, read again whenever the data or one of `keys` changes. */
@Composable
fun <T> stored(app: App, vararg keys: Any?, read: () -> T): T? {
  val revision by app.revision.collectAsStateWithLifecycle()
  val value by produceState<T?>(null, revision, *keys) { value = withContext(Dispatchers.IO) { read() } }
  return value
}

/** Runs blocking work off the main thread; returns the message for the user if it failed. */
suspend fun attempt(block: () -> Unit): String? = withContext(Dispatchers.IO) {
  try {
    block()
    null
  } catch (e: ServerError) {
    e.message
  } catch (e: IllegalArgumentException) {
    e.message
  }
}

/** "" is "no weight", "80,5" is accepted. */
fun parseWeight(text: String): Double? {
  val raw = text.trim().replace(',', '.')
  if (raw.isEmpty()) return null
  return requireNotNull(raw.toDoubleOrNull()) { "Вес должен быть числом" }
}

fun formatNumber(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString()
