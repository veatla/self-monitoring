package com.dadada.self_monitoring

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GalleryLockTest {
  private var time = 1_000_000L
  private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("lock", Context.MODE_PRIVATE)
  private val lock = GalleryLock(prefs, now = { time }, uptime = { time })

  @Test
  fun checksThePinWithoutStoringIt() {
    assertFalse(lock.hasPin)
    lock.setPin("1234")
    assertTrue(lock.hasPin)
    assertEquals(PinResult.Ok, lock.check("1234"))
    assertEquals(PinResult.Wrong, lock.check("4321"))
    assertFalse(prefs.all.values.any { it.toString().contains("1234") })
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsAShortPin() = lock.setPin("12")

  @Test
  fun makesTheUserWaitAfterFiveWrongPins() {
    lock.setPin("1234")
    repeat(4) { assertEquals(PinResult.Wrong, lock.check("0000")) }
    assertEquals(PinResult.Wait(30), lock.check("0000"))
    // Even the right PIN has to wait.
    assertEquals(PinResult.Wait(30), lock.check("1234"))
    time += 30_000
    assertEquals(PinResult.Ok, lock.check("1234"))
    assertEquals(PinResult.Wrong, lock.check("0000"))
  }

  @Test
  fun locksWhenTheAppIsHidden() {
    lock.unlock()
    lock.appHidden()
    assertFalse(lock.unlocked.value)
  }

  @Test
  fun staysOpenWhileTheCameraIsUsedBriefly() {
    lock.unlock()
    lock.externalOpened()
    lock.appHidden()
    time += 60_000
    lock.externalClosed()
    assertTrue(lock.unlocked.value)

    lock.externalOpened()
    lock.appHidden()
    time += 6 * 60_000
    lock.externalClosed()
    assertFalse(lock.unlocked.value)
  }

  @Test
  fun clearForgetsEverything() {
    lock.setPin("1234")
    lock.setFingerprint(true)
    lock.unlock()
    lock.clear()
    assertFalse(lock.hasPin)
    assertNull(lock.fingerprint)
    assertFalse(lock.unlocked.value)
  }
}
