package com.dadada.self_monitoring

import com.dadada.self_monitoring.data.MediaCursor
import com.dadada.self_monitoring.data.MediaItem
import com.dadada.self_monitoring.data.MediaPage
import com.dadada.self_monitoring.data.reloadLoaded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTest {
  private fun item(time: Long) = MediaItem("$time", "photo", time, "", "")

  /** The server's list: newest first, two per page. */
  private fun server(vararg times: Long): (MediaCursor?) -> MediaPage = { before ->
    val from = before?.n?.toInt() ?: 0
    val next = if (from + 2 < times.size) MediaCursor(0, from + 2L) else null
    MediaPage(times.drop(from).take(2).map(::item), next)
  }

  private fun ids(page: MediaPage) = page.items.map { it.id }

  @Test
  fun deletedFilesDisappearFromEveryLoadedPage() {
    // Loaded 9..5; 8 and the oldest, 5, were deleted elsewhere.
    val page = reloadLoaded(item(5), server(9, 7, 6))
    assertEquals(listOf("9", "7", "6"), ids(page))
    assertNull(page.next)
  }

  @Test
  fun readsNoFurtherThanWhatWasLoaded() {
    val page = reloadLoaded(item(8), server(10, 9, 8, 7, 6, 5))
    assertEquals(listOf("10", "9", "8", "7"), ids(page))
    assertEquals(4L, page.next?.n)
  }

  @Test
  fun anEmptyListTakesOnePage() {
    assertEquals(listOf("3", "2"), ids(reloadLoaded(null, server(3, 2, 1))))
    assertEquals(emptyList<String>(), ids(reloadLoaded(item(1), server())))
  }
}
