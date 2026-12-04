package com.dadada.self_monitoring

import com.dadada.self_monitoring.data.DONE
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.DayTask
import com.dadada.self_monitoring.data.SKIPPED
import com.dadada.self_monitoring.data.Settings
import com.dadada.self_monitoring.data.allDone
import com.dadada.self_monitoring.data.baseUrl
import com.dadada.self_monitoring.data.buildRecord
import com.dadada.self_monitoring.data.wsUrl
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaysTest {
  private val today = "2026-02-02"

  private fun existing(date: String, status: String = "pending") =
    DayRecord(date, status, tasks = listOf(DayTask("squats", "old", 1, done = true)), updatedAt = 1)

  @Test
  fun pastAndDoneDaysKeepTheirOwnTasks() {
    assertEquals("old", buildRecord("2026-01-01", existing("2026-01-01"), Settings(), today).tasks.single().title)
    assertEquals("old", buildRecord(today, existing(today, DONE), Settings(), today).tasks.single().title)
  }

  @Test
  fun todayFollowsSettingsAndKeepsDoneFlagsAndExtras() {
    val extra = DayTask("extra-1", "Пресс", 20, done = true, extra = true)
    val before = existing(today).let { it.copy(tasks = it.tasks + extra) }
    val record = buildRecord(today, before, Settings(), today)
    assertEquals(listOf("Приседания", "Отжимания", "Пресс"), record.tasks.map { it.title })
    assertEquals(listOf(true, false, true), record.tasks.map { it.done })
    assertFalse(allDone(record))
  }

  @Test
  fun reminderHangsFromTheFirstTimeUntilTheDayIsClosed() {
    val record = buildRecord(today, null, Settings(), today)
    val times = listOf("18:00", "10:00", "bad")
    assertFalse(reminderDue(record, times, LocalTime.of(9, 59)))
    assertTrue(reminderDue(record, times, LocalTime.of(10, 0)))
    assertTrue(reminderDue(record, times, LocalTime.of(23, 59)))
    assertFalse(reminderDue(record.copy(status = DONE), times, LocalTime.of(12, 0)))
    assertFalse(reminderDue(record.copy(status = SKIPPED), times, LocalTime.of(12, 0)))
    assertFalse(reminderDue(record.copy(tasks = emptyList()), times, LocalTime.of(12, 0)))
    assertFalse(reminderDue(record, emptyList(), LocalTime.of(12, 0)))
  }

  @Test
  fun serverAddresses() {
    assertEquals("http://1.2.3.4", baseUrl("http://1.2.3.4"))
    assertEquals("https://example.com", baseUrl(" https://example.com/ "))
    assertEquals("https://example.com/sub", baseUrl("https://example.com/sub/api/sync"))
    assertEquals("ws://1.2.3.4:8787/api/ws", wsUrl("http://1.2.3.4:8787"))
    assertEquals("wss://example.com/api/ws", wsUrl(" https://example.com/api/sync "))
  }

  @Test
  fun eyeRestCountsOnlyScreenTime() {
    val timer = EyeRestTimer()
    val interval = 1_000L
    val rest = 100L
    assertNull(timer.remaining(0, interval))
    timer.screenOn(0, rest)
    assertEquals(600L, timer.remaining(400, interval))
    timer.screenOff(400)
    // A short glance away keeps the count.
    timer.screenOn(450, rest)
    assertEquals(600L, timer.remaining(450, interval))
    timer.screenOff(550)
    // A long enough pause is a rest.
    timer.screenOn(650, rest)
    assertEquals(1_000L, timer.remaining(650, interval))
    assertEquals(0L, timer.remaining(5_000, interval))
    timer.snooze(5_000, interval, 300)
    assertEquals(300L, timer.remaining(5_000, interval))
    timer.reset(5_100)
    assertEquals(1_000L, timer.remaining(5_100, interval))
  }
}
