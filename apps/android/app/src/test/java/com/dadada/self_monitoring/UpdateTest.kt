package com.dadada.self_monitoring

import com.dadada.self_monitoring.data.Release
import com.dadada.self_monitoring.data.isNewer
import com.dadada.self_monitoring.data.newerRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric for the real org.json.
@RunWith(RobolectricTestRunner::class)
class UpdateTest {
  private val json = """{"tag_name": "v1.10.0", "assets": [
    {"name": "setup.exe", "digest": "sha256:00", "browser_download_url": "https://example.com/setup.exe"},
    {"name": "app.apk", "digest": "sha256:AB", "browser_download_url": "https://example.com/app.apk"}]}"""

  @Test
  fun comparesVersionsByNumber() {
    assertTrue(isNewer("v1.10.0", "1.9.3"))
    assertTrue(isNewer("1.2.1", "1.2"))
    assertFalse(isNewer("v1.2.0", "1.2"))
    assertFalse(isNewer("1.1.9", "1.2.0"))
    assertFalse(isNewer("v2.0-beta", "1.0"))
  }

  @Test
  fun picksTheApkOfANewerRelease() {
    assertEquals(Release("1.10.0", "https://example.com/app.apk", "ab"), newerRelease(json, "1.2.0"))
    assertNull(newerRelease(json, "1.10.0"))
    assertNull(newerRelease(json.replace("sha256:AB", ""), "1.2.0"))
    assertNull(newerRelease("not json", "1.2.0"))
  }
}
