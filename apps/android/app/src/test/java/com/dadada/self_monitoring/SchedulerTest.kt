package com.dadada.self_monitoring

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SchedulerTest {
  private fun at(hour: Int, minute: Int): Calendar =
    Calendar.getInstance().apply {
      set(2026, Calendar.JANUARY, 10, hour, minute, 0)
      set(Calendar.MILLISECOND, 0)
    }

  @Test
  fun laterToday() {
    val next = Calendar.getInstance().apply { timeInMillis = Scheduler.nextTrigger("18:00", at(10, 0))!! }
    assertEquals(10, next.get(Calendar.DAY_OF_MONTH))
    assertEquals(18, next.get(Calendar.HOUR_OF_DAY))
  }

  @Test
  fun alreadyPassedMovesToTomorrow() {
    val next = Calendar.getInstance().apply { timeInMillis = Scheduler.nextTrigger("10:00", at(10, 0))!! }
    assertEquals(11, next.get(Calendar.DAY_OF_MONTH))
    assertEquals(10, next.get(Calendar.HOUR_OF_DAY))
  }

  @Test
  fun malformedTimesAreIgnored() {
    assertNull(Scheduler.nextTrigger("25:00", at(10, 0)))
    assertNull(Scheduler.nextTrigger("abc", at(10, 0)))
    assertNull(Scheduler.nextTrigger("10:60", at(10, 0)))
    assertNull(Scheduler.nextTrigger("10:00:00", at(10, 0)))
    assertNull(Scheduler.nextTrigger("", at(10, 0)))
  }
}
