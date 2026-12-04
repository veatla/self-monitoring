package com.dadada.self_monitoring.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

fun wsUrl(serverUrl: String): String {
  val base = baseUrl(serverUrl)
  val socket = when {
    base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
    base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
    else -> "ws://$base"
  }
  return "$socket/api/ws"
}

/**
 * WebSocket to `/api/ws`. The server only says that something changed. Runs until
 * the calling coroutine is cancelled, which happens when the app leaves the screen,
 * so the radio can sleep. Reconnects with a delay of 2 to 60 seconds.
 */
suspend fun listenForChanges(http: OkHttpClient, url: String, token: String, onEvent: suspend (String) -> Unit) {
  // The server pings every 25 s; our own pings detect a dead link.
  val client = http.newBuilder().pingInterval(30, TimeUnit.SECONDS).build()
  var wait = 2_000L
  while (true) {
    val events = Channel<String>(Channel.UNLIMITED)
    val opened = CompletableDeferred<Unit>()
    val request = Request.Builder().url(wsUrl(url)).header("Authorization", "Bearer $token").build()
    val socket = client.newWebSocket(request, object : WebSocketListener() {
      override fun onOpen(webSocket: WebSocket, response: Response) {
        opened.complete(Unit)
        // Catch up with whatever changed while the link was down.
        events.trySend("all")
      }

      override fun onMessage(webSocket: WebSocket, text: String) {
        events.trySend(text)
      }

      override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(1000, null)
        events.close()
      }

      override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        events.close()
      }
    })
    try {
      for (event in events) onEvent(event)
    } finally {
      socket.cancel()
    }
    if (opened.isCompleted) wait = 2_000L
    delay(wait)
    wait = (wait * 2).coerceAtMost(60_000L)
  }
}
