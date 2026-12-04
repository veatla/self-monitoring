package com.dadada.self_monitoring

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.dadada.self_monitoring.data.MediaApi
import com.dadada.self_monitoring.data.ServerError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Upload(
  val id: Long,
  val uri: Uri,
  val isVideo: Boolean,
  /** A file the app created with the camera; deleted once it is no longer needed. */
  val temp: File?,
  /** 0..1 */
  val progress: Float = 0f,
  val error: String? = null,
)

private class StorageError(val code: Int) : IOException("Хранилище ответило кодом $code")

/**
 * Uploads to B2 through presigned URLs, one at a time (parallel uploads would only
 * compete for a phone uplink). Lives as long as the process, not the screen.
 * Nothing is written to the device gallery.
 */
class Uploads(
  private val context: Context,
  private val scope: CoroutineScope,
  private val api: MediaApi,
  private val http: OkHttpClient,
) {
  val items = MutableStateFlow<List<Upload>>(emptyList())

  /** Emits after a file has reached the server. */
  val finished = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

  private val queue = Mutex()
  private val jobs = ConcurrentHashMap<Long, Job>()
  private val counter = AtomicLong()

  fun add(uri: Uri, temp: File? = null) {
    val id = counter.incrementAndGet()
    val isVideo = contentTypeOf(uri, temp).startsWith("video/")
    items.update { listOf(Upload(id, uri, isVideo, temp)) + it }
    start(id)
  }

  /** The center button: cancel while uploading or queued, retry after a failure. */
  fun toggle(id: Long) {
    val upload = items.value.find { it.id == id } ?: return
    if (upload.error != null) {
      start(id)
    } else {
      jobs.remove(id)?.cancel()
      drop(upload)
    }
  }

  private fun change(id: Long, f: (Upload) -> Upload) = items.update { list -> list.map { if (it.id == id) f(it) else it } }

  private fun drop(upload: Upload) {
    upload.temp?.delete()
    items.update { list -> list.filterNot { it.id == upload.id } }
  }

  private fun start(id: Long) {
    change(id) { it.copy(error = null, progress = 0f) }
    jobs[id] = scope.launch {
      queue.withLock {
        val upload = items.value.find { it.id == id } ?: return@withLock
        try {
          send(upload)
          drop(upload)
          finished.tryEmit(Unit)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          change(id) { it.copy(error = e.message ?: e.javaClass.simpleName) }
        }
      }
    }
  }

  private fun contentTypeOf(uri: Uri, temp: File?): String {
    context.contentResolver.getType(uri)?.let { return it }
    val name = temp?.name ?: uri.lastPathSegment.orEmpty()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: ""
  }

  private fun query(uri: Uri, column: String): Long? = runCatching {
    context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
      if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
    }
  }.getOrNull()

  private suspend fun send(upload: Upload) {
    val contentType = contentTypeOf(upload.uri, upload.temp)
    val kind = when {
      contentType.startsWith("image/") -> "photo"
      contentType.startsWith("video/") -> "video"
      else -> throw ServerError("Неподдерживаемый тип файла")
    }
    val size = upload.temp?.length()
      ?: query(upload.uri, OpenableColumns.SIZE)
      ?: context.contentResolver.openAssetFileDescriptor(upload.uri, "r")?.use { it.length }
      ?: -1L
    if (size <= 0) throw ServerError("Файл пуст или недоступен")
    val takenAt = upload.temp?.lastModified()
      ?: query(upload.uri, "datetaken")?.takeIf { it > 0 }
      ?: query(upload.uri, "last_modified")?.takeIf { it > 0 }
      ?: System.currentTimeMillis()

    // The server makes photo previews itself; it cannot decode video, so those come from here.
    val thumb = if (kind == "video") videoThumb(upload.uri) else null
    val target = api.init(kind, contentType, size, takenAt, thumb != null)
    put(target.uploadUrl) {
      UriBody(upload.uri, contentType, size) { sent ->
        change(upload.id) { it.copy(progress = (sent.toFloat() / size).coerceAtMost(0.99f)) }
      }
    }
    if (thumb != null && target.thumbUploadUrl != null) {
      put(target.thumbUploadUrl) { thumb.toRequestBody("image/jpeg".toMediaTypeOrNull()) }
    }
    currentCoroutineContext().ensureActive()
    api.complete(target.id)
  }

  /** A small JPEG frame of a video, or null when it cannot be decoded here. */
  private fun videoThumb(uri: Uri): ByteArray? {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(context, uri)
      val frame = retriever.getFrameAtTime(1_000_000) ?: return null
      val scale = minOf(1f, 360f / maxOf(frame.width, frame.height))
      val small = Bitmap.createScaledBitmap(
        frame, maxOf(1, (frame.width * scale).toInt()), maxOf(1, (frame.height * scale).toInt()), true,
      )
      ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    } catch (_: Exception) {
      null
    } finally {
      retriever.release()
    }
  }

  /** B2 sometimes answers 500/503 and asks to retry; 4xx answers are final. */
  private suspend fun put(url: String, body: () -> RequestBody) {
    val delays = listOf(1_000L, 3_000L, 7_000L)
    var attempt = 0
    while (true) {
      try {
        execute(Request.Builder().url(url).put(body()).build())
        return
      } catch (e: IOException) {
        val retryable = e !is StorageError || e.code >= 500
        if (!retryable || attempt >= delays.size) {
          throw ServerError(if (e is StorageError) e.message!! else "Не удалось отправить файл в хранилище: ${e.message}")
        }
        delay(delays[attempt++])
      }
    }
  }

  private suspend fun execute(request: Request): Unit = suspendCancellableCoroutine { cont ->
    val call = http.newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {
        cont.resumeWithException(e)
      }

      override fun onResponse(call: Call, response: Response) {
        response.use {
          if (it.isSuccessful) cont.resume(Unit) else cont.resumeWithException(StorageError(it.code))
        }
      }
    })
  }

  private inner class UriBody(
    private val uri: Uri,
    private val type: String,
    private val size: Long,
    private val onSent: (Long) -> Unit,
  ) : RequestBody() {
    override fun contentType() = type.toMediaTypeOrNull()
    override fun contentLength() = size

    override fun writeTo(sink: BufferedSink) {
      val input = context.contentResolver.openInputStream(uri) ?: throw IOException("файл недоступен")
      input.source().use { source ->
        var sent = 0L
        var reported = 0L
        while (true) {
          val read = source.read(sink.buffer, 64L * 1024)
          if (read < 0) break
          sink.emitCompleteSegments()
          sent += read
          // Not every chunk: the screen only needs about a hundred updates.
          if (sent - reported >= size / 100) {
            reported = sent
            onSent(sent)
          }
        }
      }
    }
  }
}
