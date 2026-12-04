package com.dadada.self_monitoring

import androidx.test.core.app.ApplicationProvider
import com.dadada.self_monitoring.data.DONE
import com.dadada.self_monitoring.data.DayRecord
import com.dadada.self_monitoring.data.DayTask
import com.dadada.self_monitoring.data.Days
import com.dadada.self_monitoring.data.Db
import com.dadada.self_monitoring.data.HealthRecord
import com.dadada.self_monitoring.data.SKIPPED
import com.dadada.self_monitoring.data.Settings
import com.dadada.self_monitoring.data.SettingsStore
import com.dadada.self_monitoring.data.StepsRecord
import com.dadada.self_monitoring.data.today
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StorageTest {
  private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
  private val db = Db(context, null)

  @After
  fun close() = db.close()

  private fun day(date: String, status: String, updatedAt: Long) =
    DayRecord(date, status, 80.5, "c", listOf(DayTask("a", "A", 3, done = true)), updatedAt)

  @Test
  fun upsertAndMarkCleanSkipsRowsEditedAfterPush() {
    db.upsertDay(day("2026-01-01", DONE, 10))
    db.upsertDay(day("2026-01-01", SKIPPED, 20))
    db.markClean("days", "2026-01-01", 10)
    assertEquals(1, db.dirtyDays().size)
    db.markClean("days", "2026-01-01", 20)
    assertTrue(db.dirtyDays().isEmpty())
    assertEquals(80.5, db.getDay("2026-01-01")!!.weightKg!!, 0.0)
  }

  @Test
  fun remoteDayOnlyWinsWhenNewer() {
    db.upsertDay(day("2026-01-01", DONE, 100))
    db.applyRemoteDay(day("2026-01-01", SKIPPED, 50))
    assertEquals(DONE, db.getDay("2026-01-01")!!.status)
    db.applyRemoteDay(day("2026-01-01", SKIPPED, 200))
    assertEquals(SKIPPED, db.getDay("2026-01-01")!!.status)
    assertTrue(db.dirtyDays().isEmpty())
  }

  @Test
  fun unchangedStepsAndHealthAreNotResent() {
    assertTrue(db.saveLocalSteps("2026-01-01", 1000))
    assertFalse(db.saveLocalSteps("2026-01-01", 1000))
    assertTrue(db.saveLocalHealth("2026-01-01", JSONObject("""{"hr_avg":70,"sleep_min":420}""")))
    assertFalse(db.saveLocalHealth("2026-01-01", JSONObject("""{"sleep_min":420,"hr_avg":70}""")))
    assertTrue(db.saveLocalHealth("2026-01-01", JSONObject("""{"hr_avg":72}""")))
    // A read that lacks some metrics keeps the ones found earlier.
    assertEquals(420, db.dirtyHealth().single().data.getInt("sleep_min"))
  }

  @Test
  fun rangeIncludesDaysThatOnlyHaveStepsOrHealth() {
    db.upsertDay(day("2026-01-02", DONE, 10))
    db.applyRemoteSteps(StepsRecord("2026-01-02", 5000, 1))
    db.applyRemoteHealth(HealthRecord("2026-01-03", JSONObject("""{"hr_avg":65}"""), 1))
    val days = db.daysRange("2026-01-01", "2026-01-31")
    assertEquals(2, days.size)
    assertEquals(5000L, days[0].steps)
    assertEquals(65, days[1].health!!.getInt("hr_avg"))
  }

  @Test
  fun doneRequiresAllTasksAndCompletingAfterASkipWorks() {
    val days = Days(db) { Settings() }
    assertThrows(IllegalArgumentException::class.java) { days.finalize(DONE) }
    days.finalize(SKIPPED, 80.0, "дела")
    days.completeAll()
    val record = db.getDay(today())!!
    assertEquals(DONE, record.status)
    assertEquals("дела", record.comment)
    assertTrue(record.tasks.all { it.done })
  }

  @Test
  fun opensTheDatabaseOfThePreviousApp() {
    val file = File(context.cacheDir, "old.db")
    file.delete()
    android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use {
      it.execSQL(
        "CREATE TABLE days (date TEXT PRIMARY KEY, status TEXT NOT NULL, weight_kg REAL, comment TEXT NOT NULL DEFAULT '', " +
          "tasks TEXT NOT NULL DEFAULT '[]', updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1)"
      )
      it.execSQL("CREATE TABLE steps (date TEXT PRIMARY KEY, steps INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
      it.execSQL(
        """INSERT INTO days VALUES ('2026-01-01','done',NULL,'',
          '[{"id":"a","title":"A","count":3,"done":true}]',5,0)"""
      )
    }
    Db(context, file.absolutePath).use {
      assertEquals("A", it.getDay("2026-01-01")!!.tasks.single().title)
      assertTrue(it.saveLocalSteps("2026-01-01", 10))
    }
  }

  @Test
  fun settingsKeepUnknownKeys() {
    val file = File(context.cacheDir, "settings.json")
    file.writeText("""{"steps_goal":5000,"sync_token":"t","toggle_hotkey":"X"}""")
    val store = SettingsStore(file)
    assertEquals(5000, store.load().stepsGoal)
    store.update { it.copy(stepsGoal = 7000) }
    assertEquals(7000, store.load().stepsGoal)
    assertEquals("t", store.load().syncToken)
    assertEquals("X", JSONObject(file.readText()).getString("toggle_hotkey"))
  }
}
