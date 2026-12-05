package com.dadada.self_monitoring.data

import org.json.JSONObject
import java.util.TimeZone

data class MediaItem(
  val id: String,
  val kind: String,
  val takenAt: Long,
  /** Presigned URL of the original, valid for about an hour. */
  val url: String,
  /** Small preview; the URL never changes, so it is cached. */
  val thumbUrl: String,
)

data class MediaCursor(val takenAt: Long, val n: Long)

data class MediaPage(val items: List<MediaItem>, val next: MediaCursor?)

data class MediaAlbum(val day: String, val count: Int, val coverUrl: String)

data class MediaAlbums(val albums: List<MediaAlbum>, val next: String?)

data class UploadTarget(val id: String, val uploadUrl: String, val thumbUploadUrl: String?)

/**
 * Reads pages from the top until [oldest], the last file already loaded, is covered, so files added
 * and deleted elsewhere show up while the part already scrolled through stays.
 */
fun reloadLoaded(oldest: MediaItem?, fetch: (MediaCursor?) -> MediaPage): MediaPage {
  val items = mutableListOf<MediaItem>()
  var cursor: MediaCursor? = null
  do {
    val page = fetch(cursor)
    items += page.items
    cursor = page.next
    val covered = oldest == null ||
      items.any { it.id == oldest.id } ||
      items.lastOrNull()?.let { it.takenAt < oldest.takenAt } == true
  } while (cursor != null && !covered)
  return MediaPage(items, cursor)
}

/** Gallery calls. The sync server owns the B2 keys and returns presigned URLs. */
class MediaApi(private val settings: SettingsStore, private val server: Server) {
  private fun post(path: String, body: JSONObject): String {
    val token = settings.load().syncToken
    if (token.isEmpty()) throw ServerError("Войдите на сервер синхронизации")
    return server.post("media/$path", body, token)
  }

  private fun absolute(url: String) = if (url.startsWith("/")) baseUrl(server.url) + url else url

  /** Minutes east of UTC, so the server knows where the user's day starts. */
  private fun tzOffsetMin() = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

  fun list(before: MediaCursor?, day: String?): MediaPage {
    val body = JSONObject().put("limit", 60).put("tz_offset_min", tzOffsetMin())
    if (before != null) body.put("before", JSONObject().put("taken_at", before.takenAt).put("n", before.n))
    if (day != null) body.put("day", day)
    return parseResponse(post("list", body)) { o ->
      MediaPage(
        o.getJSONArray("items").objects().map {
          MediaItem(
            it.getString("id"), it.getString("kind"), it.getLong("taken_at"),
            it.getString("url"), absolute(it.getString("thumb_url")),
          )
        },
        o.optJSONObject("next_before")?.let { MediaCursor(it.getLong("taken_at"), it.getLong("n")) },
      )
    }
  }

  fun albums(before: String?): MediaAlbums {
    val body = JSONObject().put("tz_offset_min", tzOffsetMin())
    if (before != null) body.put("before", before)
    return parseResponse(post("albums", body)) { o ->
      MediaAlbums(
        o.getJSONArray("albums").objects().map {
          MediaAlbum(it.getString("day"), it.getInt("count"), absolute(it.getString("cover_thumb_url")))
        },
        if (o.isNull("next_before")) null else o.getString("next_before"),
      )
    }
  }

  fun init(kind: String, contentType: String, size: Long, takenAt: Long, thumb: Boolean): UploadTarget {
    val body = JSONObject()
      .put("kind", kind).put("content_type", contentType).put("size", size)
      .put("taken_at", takenAt).put("thumb", thumb)
    return parseResponse(post("init", body)) {
      UploadTarget(
        it.getString("id"), it.getString("upload_url"),
        if (it.isNull("thumb_upload_url")) null else it.getString("thumb_upload_url"),
      )
    }
  }

  fun complete(id: String) {
    post("complete", JSONObject().put("id", id))
  }

  fun delete(id: String) {
    post("delete", JSONObject().put("id", id))
  }
}
