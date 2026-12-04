package com.dadada.self_monitoring.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as PlayerItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.dadada.self_monitoring.App
import com.dadada.self_monitoring.Upload
import com.dadada.self_monitoring.data.MediaAlbum
import com.dadada.self_monitoring.data.MediaCursor
import com.dadada.self_monitoring.data.MediaItem
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Russian = Locale.forLanguageTag("ru-RU")

private fun localDay(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

private fun dayTitle(key: String): String {
  val date = LocalDate.parse(key)
  val today = LocalDate.now()
  if (date == today) return "Сегодня"
  if (date == today.minusDays(1)) return "Вчера"
  val pattern = if (date.year == today.year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy"
  return DateTimeFormatter.ofPattern(pattern, Russian).format(date).replaceFirstChar { it.uppercase(Russian) }
}

private fun moment(ms: Long): String =
  DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Russian).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** What the grid shows: one page chain of the timeline, of one album, or of the albums. */
private data class Listing(
  val items: List<MediaItem> = emptyList(),
  val albums: List<MediaAlbum> = emptyList(),
  val nextItem: MediaCursor? = null,
  val nextAlbum: String? = null,
  val loaded: Boolean = false,
) {
  val hasMore get() = nextItem != null || nextAlbum != null
}

private fun captureFile(context: Context, extension: String): Pair<File, Uri> {
  val dir = File(context.cacheDir, "capture").apply { mkdirs() }
  val file = File(dir, "${System.currentTimeMillis()}.$extension")
  return file to FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaScreen(app: App) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var albumsView by rememberSaveable { mutableStateOf(false) }
  /** Day of the opened album, or null. */
  var album by rememberSaveable { mutableStateOf<String?>(null) }
  var listing by remember { mutableStateOf(Listing()) }
  var loading by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var opened by remember { mutableStateOf<MediaItem?>(null) }
  val uploads by app.uploads.items.collectAsStateWithLifecycle()
  // Bumped on every reset so a slow response for the previous view is ignored.
  val generation = remember { intArrayOf(0) }
  val showAlbums = albumsView && album == null

  fun load(reset: Boolean) {
    if (loading && !reset) return
    if (reset) generation[0]++
    val mine = generation[0]
    val before = if (reset) Listing() else listing
    val day = album
    val albums = showAlbums
    loading = true
    error = null
    scope.launch {
      var next: Listing? = null
      val failure = attempt {
        next = if (albums) {
          val page = app.media.albums(before.nextAlbum)
          Listing(albums = before.albums + page.albums, nextAlbum = page.next, loaded = true)
        } else {
          val page = app.media.list(before.nextItem, day)
          Listing(items = before.items + page.items, nextItem = page.next, loaded = true)
        }
      }
      if (mine != generation[0]) return@launch
      next?.let { listing = it }
      error = failure
      loading = false
    }
  }

  /** Merges in the newest page, so the part already scrolled through stays. */
  fun refreshHead() {
    if (showAlbums) return load(true)
    val mine = generation[0]
    val day = album
    scope.launch {
      var fresh = emptyList<MediaItem>()
      val failure = attempt { fresh = app.media.list(null, day).items }
      if (mine != generation[0]) return@launch
      error = failure
      val known = listing.items.map { it.id }.toSet()
      listing = listing.copy(items = (fresh.filterNot { it.id in known } + listing.items).sortedByDescending { it.takenAt })
    }
  }

  LaunchedEffect(albumsView, album) {
    listing = Listing()
    load(true)
  }
  LaunchedEffect(albumsView, album) { app.uploads.finished.collect { refreshHead() } }
  // A file was added or removed from another device.
  LaunchedEffect(albumsView, album) { app.mediaChanged.collect { refreshHead() } }

  // Camera shots go to a private file that is deleted after the upload.
  var capturePath by rememberSaveable { mutableStateOf<String?>(null) }
  var captureUri by rememberSaveable { mutableStateOf<String?>(null) }
  fun captured(ok: Boolean) {
    val file = capturePath?.let(::File)
    val uri = captureUri?.let(Uri::parse)
    capturePath = null
    if (file != null && uri != null) {
      if (ok && file.length() > 0) app.uploads.add(uri, file) else file.delete()
    }
    app.galleryLock.externalClosed()
  }
  val photo = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured(it) }
  val video = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { captured(it) }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
    uris.forEach { app.uploads.add(it) }
    app.galleryLock.externalClosed()
  }
  fun shoot(extension: String, launch: (Uri) -> Unit) {
    val (file, uri) = captureFile(context, extension)
    capturePath = file.absolutePath
    captureUri = uri.toString()
    // The camera covers the app; that must not lock the gallery.
    app.galleryLock.externalOpened()
    try {
      launch(uri)
    } catch (e: android.content.ActivityNotFoundException) {
      app.galleryLock.externalClosed()
      error = "На телефоне нет приложения камеры"
    }
  }

  val grid = rememberLazyGridState()
  val nearEnd by remember {
    derivedStateOf {
      val info = grid.layoutInfo
      (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 12
    }
  }
  // Infinite scroll.
  LaunchedEffect(nearEnd, listing, loading) {
    if (nearEnd && listing.hasMore && !loading && error == null) load(false)
  }

  LazyVerticalGrid(
    columns = GridCells.Adaptive(108.dp),
    state = grid,
    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    item(span = { GridItemSpan(maxLineSpan) }) {
      Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(onClick = { shoot("jpg") { photo.launch(it) } }) { Text("Фото") }
          Button(onClick = { shoot("mp4") { video.launch(it) } }) { Text("Видео") }
          FilledTonalButton(onClick = {
            app.galleryLock.externalOpened()
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
          }) { Text("Из галереи") }
        }
        val day = album
        if (day != null) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { album = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "К альбомам") }
            Text(dayTitle(day), style = MaterialTheme.typography.titleSmall)
          }
        } else {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!albumsView, onClick = { albumsView = false }, label = { Text("Лента") })
            FilterChip(albumsView, onClick = { albumsView = true }, label = { Text("Альбомы") })
          }
        }
        error?.let {
          ErrorText(it)
          TextButton(onClick = { load(listing.items.isEmpty() && listing.albums.isEmpty()) }) { Text("Повторить") }
        }
      }
    }

    if (showAlbums) {
      items(listing.albums, key = { "album-${it.day}" }) { a ->
        Tile(onClick = { album = a.day }) {
          Preview(a.coverUrl)
          Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xB0000000)).padding(6.dp)) {
            Text(dayTitle(a.day), style = MaterialTheme.typography.labelSmall)
            Note(a.count.toString())
          }
        }
      }
    } else {
      if (uploads.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) { Note("Загружается") }
        items(uploads, key = { "upload-${it.id}" }) { UploadTile(it) { app.uploads.toggle(it.id) } }
        uploads.firstNotNullOfOrNull { it.error }?.let { message ->
          item(span = { GridItemSpan(maxLineSpan) }) { ErrorText(message) }
        }
      }
      listing.items.groupBy { localDay(it.takenAt) }.forEach { (day, group) ->
        if (album == null) {
          item(key = "day-$day", span = { GridItemSpan(maxLineSpan) }) {
            Text(dayTitle(day), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
          }
        }
        items(group, key = { it.id }) { item ->
          Tile(onClick = { opened = item }) {
            Preview(item.thumbUrl)
            if (item.kind == "video") {
              Icon(Icons.Filled.PlayArrow, "Видео", Modifier.align(Alignment.BottomEnd).padding(4.dp))
            }
          }
        }
      }
    }

    item(span = { GridItemSpan(maxLineSpan) }) {
      Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        val empty = if (showAlbums) listing.albums.isEmpty() else listing.items.isEmpty() && uploads.isEmpty()
        when {
          loading -> CircularProgressIndicator()
          listing.loaded && empty && error == null -> Note(
            when {
              showAlbums -> "Альбомов пока нет. Они появляются сами, по одному на каждый день."
              album != null -> "В этот день ничего нет."
              else -> "Пока пусто. Снимите фото или видео, оно уйдёт в хранилище и не попадёт в галерею телефона."
            }
          )
        }
      }
    }
  }

  opened?.let { item ->
    Viewer(
      item,
      onClose = { opened = null },
      onDelete = {
        scope.launch {
          val failure = attempt { app.media.delete(item.id) }
          error = failure
          if (failure == null) listing = listing.copy(items = listing.items.filterNot { it.id == item.id })
          opened = null
        }
      },
    )
  }
}

@Composable
private fun Tile(onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
  Box(
    Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
      .clickable(onClick = onClick),
    content = content,
  )
}

/** Previews have stable URLs, so Coil's disk cache downloads each one once. */
@Composable
private fun Preview(model: Any) {
  AsyncImage(model, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
private fun UploadTile(upload: Upload, onAction: () -> Unit) {
  Tile(onClick = onAction) {
    if (!upload.isVideo) Preview(upload.uri)
    Box(Modifier.fillMaxSize().background(Color(0x73000000)), contentAlignment = Alignment.Center) {
      if (upload.error == null) CircularProgressIndicator(progress = { upload.progress }, Modifier.size(52.dp), color = Color.White)
      Icon(
        if (upload.error == null) Icons.Filled.Close else Icons.Filled.Refresh,
        if (upload.error == null) "Отменить" else "Повторить",
        tint = Color.White,
      )
    }
    if (upload.error == null) Text("${(upload.progress * 100).toInt()}%", Modifier.align(Alignment.BottomCenter))
  }
}

@Composable
private fun Viewer(item: MediaItem, onClose: () -> Unit, onDelete: () -> Unit) {
  var confirm by remember { mutableStateOf(false) }
  Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Column(Modifier.safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть") }
          Text(moment(item.takenAt), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
          IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.Delete, "Удалить", tint = MaterialTheme.colorScheme.error) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
          if (item.kind == "video") {
            Video(item.url)
          } else {
            // Originals are not kept on the device.
            AsyncImage(
              ImageRequest.Builder(LocalContext.current).data(item.url).diskCachePolicy(CachePolicy.DISABLED).build(),
              contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            )
          }
        }
      }
    }
  }
  if (confirm) {
    AlertDialog(
      onDismissRequest = { confirm = false },
      title = { Text("Удалить файл?") },
      text = { Text("Файл будет удалён из хранилища. Это нельзя отменить.") },
      confirmButton = {
        TextButton(onClick = {
          confirm = false
          onDelete()
        }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
      },
      dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
    )
  }
}

@Composable
private fun Video(url: String) {
  val context = LocalContext.current
  val player = remember(url) {
    ExoPlayer.Builder(context).build().apply {
      setMediaItem(PlayerItem.fromUri(url))
      prepare()
    }
  }
  DisposableEffect(player) { onDispose { player.release() } }
  AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxSize())
}
