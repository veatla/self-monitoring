package com.dadada.self_monitoring.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

private const val DAY_SELECT = """SELECT d.date, d.status, d.weight_kg, d.comment, d.tasks, d.updated_at, s.steps, h.data
  FROM days d LEFT JOIN steps s ON s.date = d.date LEFT JOIN health h ON h.date = d.date"""

/**
 * SQLite storage: one row per day plus steps and health metrics. Rows are synced
 * as whole documents with last-write-wins by `updated_at`. The schema is the one
 * the previous version of the app used, so its file opens as is.
 */
class Db(context: Context, path: String?) : SQLiteOpenHelper(context, path, null, 1) {
  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """CREATE TABLE IF NOT EXISTS days (
        date TEXT PRIMARY KEY, status TEXT NOT NULL, weight_kg REAL,
        comment TEXT NOT NULL DEFAULT '', tasks TEXT NOT NULL DEFAULT '[]',
        updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1)"""
    )
    db.execSQL(
      """CREATE TABLE IF NOT EXISTS steps (
        date TEXT PRIMARY KEY, steps INTEGER NOT NULL, updated_at INTEGER NOT NULL,
        dirty INTEGER NOT NULL DEFAULT 0)"""
    )
    db.execSQL(
      """CREATE TABLE IF NOT EXISTS health (
        date TEXT PRIMARY KEY, data TEXT NOT NULL, updated_at INTEGER NOT NULL,
        dirty INTEGER NOT NULL DEFAULT 0)"""
    )
    db.execSQL("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    // Databases created before steps could be pushed lack the `dirty` column.
    val hasDirty = db.select("SELECT 1 FROM pragma_table_info('steps') WHERE name = 'dirty'") { true }.isNotEmpty()
    if (!hasDirty) db.execSQL("ALTER TABLE steps ADD COLUMN dirty INTEGER NOT NULL DEFAULT 0")
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

  private fun <T> SQLiteDatabase.select(sql: String, vararg args: String, row: (Cursor) -> T): List<T> =
    rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }

  private fun json(text: String?): JSONObject? = text?.let { runCatching { JSONObject(it) }.getOrNull() }

  private fun day(c: Cursor) = DayRecord(
    date = c.getString(0),
    status = c.getString(1),
    weightKg = if (c.isNull(2)) null else c.getDouble(2),
    comment = c.getString(3),
    tasks = runCatching { tasksFromJson(JSONArray(c.getString(4))) }.getOrDefault(emptyList()),
    updatedAt = c.getLong(5),
    steps = if (c.isNull(6)) null else c.getLong(6),
    health = json(c.getString(7)),
  )

  @Synchronized
  fun getDay(date: String): DayRecord? =
    readableDatabase.select("$DAY_SELECT WHERE d.date = ?", date, row = ::day).firstOrNull()

  /** Days in `[from, to]`. Days that only have steps or health data are included too. */
  @Synchronized
  fun daysRange(from: String, to: String): List<DayRecord> {
    val db = readableDatabase
    val days = db.select("$DAY_SELECT WHERE d.date BETWEEN ? AND ?", from, to, row = ::day)
    val orphans = db.select(
      """SELECT u.date, s.steps, h.data
         FROM (SELECT date FROM steps UNION SELECT date FROM health) u
         LEFT JOIN steps s ON s.date = u.date
         LEFT JOIN health h ON h.date = u.date
         WHERE u.date BETWEEN ? AND ? AND u.date NOT IN (SELECT date FROM days)""",
      from, to,
    ) { c -> DayRecord(date = c.getString(0), steps = if (c.isNull(1)) null else c.getLong(1), health = json(c.getString(2))) }
    return (days + orphans).sortedBy { it.date }
  }

  private fun replace(table: String, values: ContentValues) {
    writableDatabase.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  private fun putDay(day: DayRecord, dirty: Boolean) = replace("days", ContentValues().apply {
    put("date", day.date)
    put("status", day.status)
    put("weight_kg", day.weightKg)
    put("comment", day.comment)
    put("tasks", tasksToJson(day.tasks).toString())
    put("updated_at", day.updatedAt)
    put("dirty", if (dirty) 1 else 0)
  })

  private fun putSteps(r: StepsRecord, dirty: Boolean) = replace("steps", ContentValues().apply {
    put("date", r.date)
    put("steps", r.steps)
    put("updated_at", r.updatedAt)
    put("dirty", if (dirty) 1 else 0)
  })

  private fun putHealth(r: HealthRecord, dirty: Boolean) = replace("health", ContentValues().apply {
    put("date", r.date)
    put("data", r.data.toString())
    put("updated_at", r.updatedAt)
    put("dirty", if (dirty) 1 else 0)
  })

  private fun isNewer(table: String, date: String, updatedAt: Long): Boolean {
    val local = readableDatabase.select("SELECT updated_at FROM $table WHERE date = ?", date) { it.getLong(0) }.firstOrNull()
    return local == null || local < updatedAt
  }

  /** Inserts or replaces a local change and marks it for the next sync. */
  @Synchronized
  fun upsertDay(day: DayRecord) = putDay(day, dirty = true)

  /** Applies a document received from the server if it is newer than ours. */
  @Synchronized
  fun applyRemoteDay(day: DayRecord) {
    if (isNewer("days", day.date, day.updatedAt)) putDay(day, dirty = false)
  }

  @Synchronized
  fun applyRemoteSteps(r: StepsRecord) {
    if (isNewer("steps", r.date, r.updatedAt)) putSteps(r, dirty = false)
  }

  @Synchronized
  fun applyRemoteHealth(r: HealthRecord) {
    if (isNewer("health", r.date, r.updatedAt)) putHealth(r, dirty = false)
  }

  @Synchronized
  fun dirtyDays(): List<DayRecord> = readableDatabase.select("$DAY_SELECT WHERE d.dirty = 1", row = ::day)

  @Synchronized
  fun dirtySteps(): List<StepsRecord> = readableDatabase.select("SELECT date, steps, updated_at FROM steps WHERE dirty = 1") {
    StepsRecord(it.getString(0), it.getLong(1), it.getLong(2))
  }

  @Synchronized
  fun dirtyHealth(): List<HealthRecord> = readableDatabase.select("SELECT date, data, updated_at FROM health WHERE dirty = 1") {
    HealthRecord(it.getString(0), json(it.getString(1)) ?: JSONObject(), it.getLong(2))
  }

  /** Clears the dirty flag only if the row was not edited after it was pushed. */
  @Synchronized
  fun markClean(table: String, date: String, updatedAt: Long) {
    writableDatabase.execSQL("UPDATE $table SET dirty = 0 WHERE date = ? AND updated_at = ?", arrayOf<Any>(date, updatedAt))
  }

  /** Steps measured on this phone. Unchanged values are ignored to avoid sync traffic. */
  @Synchronized
  fun saveLocalSteps(date: String, steps: Long): Boolean {
    val current = readableDatabase.select("SELECT steps FROM steps WHERE date = ?", date) { it.getLong(0) }.firstOrNull()
    if (current == steps) return false
    putSteps(StepsRecord(date, steps, System.currentTimeMillis()), dirty = true)
    return true
  }

  /**
   * Metrics read on this phone. New keys overlay the stored ones: a background read
   * cannot see some metrics (workouts need the app on screen) and must not erase them.
   */
  @Synchronized
  fun saveLocalHealth(date: String, data: JSONObject): Boolean {
    val current = json(readableDatabase.select("SELECT data FROM health WHERE date = ?", date) { it.getString(0) }.firstOrNull())
    val merged = JSONObject(current?.toString() ?: "{}")
    data.keys().forEach { merged.put(it, data.get(it)) }
    if (current != null && sameJson(current, merged)) return false
    putHealth(HealthRecord(date, merged, System.currentTimeMillis()), dirty = true)
    return true
  }

  @Synchronized
  fun getMeta(key: String): String? =
    readableDatabase.select("SELECT value FROM meta WHERE key = ?", key) { it.getString(0) }.firstOrNull()

  @Synchronized
  fun setMeta(key: String, value: String) = replace("meta", ContentValues().apply {
    put("key", key)
    put("value", value)
  })
}

/** Equality of parsed JSON values regardless of key order. */
fun sameJson(a: Any?, b: Any?): Boolean = when {
  a is JSONObject && b is JSONObject ->
    a.length() == b.length() && a.keys().asSequence().all { b.has(it) && sameJson(a.get(it), b.get(it)) }
  a is JSONArray && b is JSONArray ->
    a.length() == b.length() && (0 until a.length()).all { sameJson(a.get(it), b.get(it)) }
  a is Number && b is Number -> a.toDouble() == b.toDouble()
  else -> a == b
}
