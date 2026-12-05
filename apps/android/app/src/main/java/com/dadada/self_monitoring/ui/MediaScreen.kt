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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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
import com.dadada.self_monitoring.data.MediaPage
import com.dadada.self_monitoring.data.reloadLoaded
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalMaterial3Api::class)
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

  /** Re-reads everything loaded so far: files may have been added or deleted. */
  fun refresh() {
    if (showAlbums || !listing.loaded) return load(true)
    // Supersedes any request in flight and holds back scrolling until it is done.
    generation[0]++
    val mine = generation[0]
    val day = album
    val oldest = listing.items.lastOrNull()
    loading = true
    scope.launch {
      var fresh: MediaPage? = null
      val failure = attempt { fresh = reloadLoaded(oldest) { app.media.list(it, day) } }
      if (mine != generation[0]) return@launch
      fresh?.let { listing = listing.copy(items = it.items, nextItem = it.next) }
      error = failure
      loading = false
    }
  }

  LaunchedEffect(albumsView, album) {
    listing = Listing()
    load(true)
  }
  LaunchedEffect(albumsView, album) { app.uploads.finished.collect { refresh() } }
  // A file was added or removed from another device.
  LaunchedEffect(albumsView, album) { app.mediaChanged.collect { refresh() } }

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

  var adding by rememberSaveable { mutableStateOf(false) }
  val columns = if (showAlbums) 2 else 3

  Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
      columns = GridCells.Fixed(columns),
      state = grid,
      modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
      contentPadding = PaddingValues(bottom = 96.dp),
      horizontalArrangement = Arrangement.spacedBy(if (showAlbums) 10.dp else 4.dp),
      verticalArrangement = Arrangement.spacedBy(if (showAlbums) 10.dp else 4.dp),
    ) {
      item(span = { GridItemSpan(maxLineSpan) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          val day = album
          if (day == null) {
            ScreenTitle("Галерея")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
              listOf("Лента" to false, "Альбомы" to true).forEachIndexed { i, (label, value) ->
                SegmentedButton(
                  selected = albumsView == value,
                  onClick = { albumsView = value },
                  shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
              }
            }
          } else {
            Row(Modifier.padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
              IconButton(onClick = { album = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "К альбомам") }
              Text(dayTitle(day), style = MaterialTheme.typography.headlineSmall)
            }
          }
          error?.let {
            Panel {
              ErrorText(it)
              FilledTonalButton(onClick = { load(listing.items.isEmpty() && listing.albums.isEmpty()) }) { Text("Повторить") }
            }
          }
        }
      }

      if (showAlbums) {
        items(listing.albums, key = { "album-${it.day}" }) { a ->
          Tile(onClick = { album = a.day }, corner = 20.dp) {
            Preview(a.coverUrl)
            Column(
              Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 12.dp),
            ) {
              Text(dayTitle(a.day), style = MaterialTheme.typography.titleSmall, color = Color.White)
              Text("Файлов: ${a.count}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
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
              Text(dayTitle(day), Modifier.padding(top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
            }
          }
          items(group, key = { it.id }) { item ->
            Tile(onClick = { opened = item }) {
              Preview(item.thumbUrl)
              if (item.kind == "video") {
                Icon(
                  Icons.Filled.PlayArrow, "Видео",
                  Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0x99000000), CircleShape).padding(2.dp),
                  tint = Color.White,
                )
              }
            }
          }
        }
      }

      item(span = { GridItemSpan(maxLineSpan) }) {
        val empty = if (showAlbums) listing.albums.isEmpty() else listing.items.isEmpty() && uploads.isEmpty()
        Column(
          Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = if (empty) 72.dp else 16.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          when {
            loading -> CircularProgressIndicator()
            listing.loaded && empty && error == null -> {
              Icon(Icons.Filled.PhotoLibrary, contentDescription = null, Modifier.size(56.dp), tint = Muted)
              Text(
                when {
                  showAlbums -> "Альбомов пока нет. Они появляются сами, по одному на каждый день."
                  album != null -> "В этот день ничего нет."
                  else -> "Пока пусто. Снимите фото или видео, оно уйдёт в хранилище и не попадёт в галерею телефона."
                },
                color = Muted, textAlign = TextAlign.Center,
              )
            }
          }
        }
      }
    }

    ExtendedFloatingActionButton(
      onClick = { adding = true },
      modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
      icon = { Icon(Icons.Filled.Add, "Добавить") },
      text = { Text("Добавить") },
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    )
  }

  if (adding) {
    AddSheet(
      onDismiss = { adding = false },
      onPhoto = { shoot("jpg") { photo.launch(it) } },
      onVideo = { shoot("mp4") { video.launch(it) } },
      onPick = {
        app.galleryLock.externalOpened()
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
      },
    )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(onDismiss: () -> Unit, onPhoto: () -> Unit, onVideo: () -> Unit, onPick: () -> Unit) {
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
      listOf(
        Triple(Icons.Filled.PhotoCamera, "Фото", onPhoto),
        Triple(Icons.Filled.Videocam, "Видео", onVideo),
        Triple(Icons.Filled.Collections, "Из галереи", onPick),
      ).forEach { (icon, label, action) ->
        Row(
          Modifier.fillMaxWidth().clickable {
            onDismiss()
            action()
          }.padding(horizontal = 24.dp, vertical = 16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
          Icon(icon, contentDescription = null, tint = Accent)
          Text(label, style = MaterialTheme.typography.titleMedium)
        }
      }
    }
  }
}

@Composable
private fun Tile(onClick: () -> Unit, corner: Dp = 12.dp, content: @Composable BoxScope.() -> Unit) {
  Box(
    Modifier.aspectRatio(1f).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainer)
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
    Surface(Modifier.fillMaxSize(), color = Color.Black) {
      Box(Modifier.safeDrawingPadding()) {
        Box(Modifier.fillMaxSize().padding(top = 64.dp)) {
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
        Row(
          Modifier.fillMaxWidth().padding(8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalIconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть") }
          Text(moment(item.takenAt), Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyMedium)
          FilledTonalIconButton(onClick = { confirm = true }) {
            Icon(Icons.Filled.Delete, "Удалить", tint = MaterialTheme.colorScheme.error)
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
