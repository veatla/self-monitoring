package com.dadada.self_monitoring

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Reads daily health metrics (heart rate, SpO2, blood pressure, weight, sleep,
 * calories, workouts) from Health Connect and stores one JSON object per day
 * through Rust. Each type is read only if its permission was granted, so a
 * partial grant still works. Stress has no Health Connect type and is not read.
 */
object HealthReader {
  private val TYPES: List<KClass<out Record>> = listOf(
    HeartRateRecord::class,
    OxygenSaturationRecord::class,
    BloodPressureRecord::class,
    WeightRecord::class,
    SleepSessionRecord::class,
    TotalCaloriesBurnedRecord::class,
    ActiveCaloriesBurnedRecord::class,
    ExerciseSessionRecord::class,
  )

  val PERMISSIONS: Set<String> = TYPES.map { HealthPermission.getReadPermission(it) }.toSet()

  private const val PREFS = "health_sync"
  private const val MIN_GAP_MS = 5 * 60_000L
  private const val FULL_GAP_MS = 60 * 60_000L
  private val running = java.util.concurrent.atomic.AtomicBoolean(false)

  /**
   * Day metrics for today and the previous days. Returns the number of days stored.
   * Health Connect has a request quota, so calls are throttled: a run within 5 minutes of the
   * previous one is skipped (unless [force]) and the full week is re-read at most once an hour,
   * otherwise only today and yesterday.
   */
  suspend fun syncRecent(context: Context, days: Int = 7, force: Boolean = false): Int {
    val dir = NativeBridge.dataDir(context)
    if (!StepsReader.isAvailable(context)) return 0
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    // The permission status is refreshed on every call, even when the read itself is throttled,
    // otherwise a "no access" note stays on screen after the user has granted access.
    val granted = try {
      HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
    } catch (e: Exception) {
      emptySet()
    }
    val can = { type: KClass<out Record> -> HealthPermission.getReadPermission(type) in granted }
    val missing = TYPES.filterNot(can).map { it.simpleName!!.removeSuffix("Record") }
    var status = if (missing.isEmpty()) "" else "Нет доступа к данным: ${missing.joinToString(", ")}. Health Connect → Разрешения приложений → Self Monitoring"
    if (status != prefs.getString("status", null)) {
      prefs.edit().putString("status", status).apply()
      NativeBridge.setMeta(dir, "health_status", status)
    }
    if (!force && now - prefs.getLong("last_run", 0) < MIN_GAP_MS) return 0
    if (!running.compareAndSet(false, true)) return 0
    prefs.edit().putLong("last_run", now).apply()
    return try {
      val client = HealthConnectClient.getOrCreate(context)

      val fullDue = now - prefs.getLong("last_full", 0) >= FULL_GAP_MS
      val count = if (fullDue) days else minOf(days, 2)
      val zone = ZoneId.systemDefault()
      var stored = 0
      var failure: Exception? = null
      var fullOk = true
      loop@ for (i in 0 until count) {
        val date = LocalDate.now(zone).minusDays(i.toLong())
        val start = date.atStartOfDay(zone).toInstant()
        val end = if (i == 0) Instant.now() else date.plusDays(1).atStartOfDay(zone).toInstant()
        val range = TimeRangeFilter.between(start, end)
        val json = JSONObject()

        val steps = listOf<Pair<Boolean, suspend () -> Unit>>(
          can(HeartRateRecord::class) to { heartRate(client, range, json) },
          can(OxygenSaturationRecord::class) to { oxygen(client, range, json) },
          can(BloodPressureRecord::class) to { bloodPressure(client, range, json) },
          can(WeightRecord::class) to { weight(client, range, json) },
          can(SleepSessionRecord::class) to { sleep(client, start, end, zone, json) },
          true to { calories(client, range, json, can(TotalCaloriesBurnedRecord::class), can(ActiveCaloriesBurnedRecord::class)) },
          can(ExerciseSessionRecord::class) to { workouts(client, range, json) },
        )
        for ((enabled, step) in steps) {
          if (!enabled) continue
          try {
            step()
          } catch (e: Exception) {
            // One failing metric must not drop the others; a quota error ends the run.
            Log.e("ControlMyself", "reading health data failed", e)
            fullOk = false
            if (e.message?.contains("foreground", ignoreCase = true) == true) {
              // Workouts can only be read while the app is on screen. Not an error: the previous
              // value stays (Rust merges days) and the next run from the screen retries at once.
              prefs.edit().putLong("last_run", 0).apply()
              continue
            }
            failure = e
            if (e.message?.contains("quota", ignoreCase = true) == true) {
              // Quota refills slowly: do not touch Health Connect again for an hour.
              prefs.edit().putLong("last_run", now + 60 * 60_000L - MIN_GAP_MS).apply()
              if (json.length() > 0) { NativeBridge.saveHealth(dir, date.toString(), json.toString()); stored++ }
              break@loop
            }
          }
        }

        Log.i("ControlMyself", "health $date: $json")
        if (json.length() > 0) {
          NativeBridge.saveHealth(dir, date.toString(), json.toString())
          stored++
        }
      }
      if (fullDue && fullOk) prefs.edit().putLong("last_full", now).apply()
      if (failure != null && stored == 0) {
        status = "Не удалось прочитать данные здоровья: ${failure.javaClass.simpleName} ${failure.message ?: ""}".trim()
      } else if (stored == 0 && status.isEmpty()) {
        status = "Health Connect не вернул данных здоровья за сегодня${if (count > 1) " и предыдущие дни" else ""}. Проверьте, что Mi Fitness записывает их в Health Connect"
      }
      Log.i("ControlMyself", "health sync: days=$count stored=$stored status='$status'")
      NativeBridge.setMeta(dir, "health_status", status)
      stored
    } catch (e: Exception) {
      Log.e("ControlMyself", "reading health data failed", e)
      NativeBridge.setMeta(dir, "health_status", "Не удалось прочитать данные здоровья: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
      0
    } finally {
      running.set(false)
    }
  }

  /** Reads all pages of a record type in the range. */
  private suspend fun <T : Record> readAll(client: HealthConnectClient, type: KClass<T>, range: TimeRangeFilter): List<T> {
    val out = ArrayList<T>()
    var token: String? = null
    var pages = 0
    do {
      val resp = client.readRecords(ReadRecordsRequest(type, range, pageSize = 1000, pageToken = token))
      out += resp.records
      token = resp.pageToken
      // Stop on an empty page and cap the pages: every request counts against the quota.
    } while (!token.isNullOrEmpty() && resp.records.isNotEmpty() && ++pages < 10)
    return out
  }

  private fun round1(v: Double) = Math.round(v * 10.0) / 10.0

  private suspend fun heartRate(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject) {
    val r = client.aggregate(AggregateRequest(setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX), range))
    r[HeartRateRecord.BPM_AVG]?.let { json.put("hr_avg", it) }
    r[HeartRateRecord.BPM_MIN]?.let { json.put("hr_min", it) }
    r[HeartRateRecord.BPM_MAX]?.let { json.put("hr_max", it) }
  }

  private suspend fun oxygen(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject) {
    val values = readAll(client, OxygenSaturationRecord::class, range).map { it.percentage.value }
    if (values.isNotEmpty()) json.put("spo2_avg", round1(values.average()))
  }

  private suspend fun bloodPressure(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject) {
    val records = readAll(client, BloodPressureRecord::class, range)
    if (records.isEmpty()) return
    json.put("bp_sys_avg", round1(records.map { it.systolic.inMillimetersOfMercury }.average()))
    json.put("bp_dia_avg", round1(records.map { it.diastolic.inMillimetersOfMercury }.average()))
  }

  private suspend fun weight(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject) {
    val values = readAll(client, WeightRecord::class, range).map { it.weight.inKilograms }
    if (values.isNotEmpty()) json.put("weight_kg", round1(values.average()))
  }

  /**
   * Sleep is attributed to the day the user woke up: sessions that end within the day.
   * Awake time is excluded when the session has stages.
   */
  private suspend fun sleep(client: HealthConnectClient, start: Instant, end: Instant, zone: ZoneId, json: JSONObject) {
    // Look back a day so a night that began before midnight is found.
    val range = TimeRangeFilter.between(start.minus(Duration.ofDays(1)), end)
    val sessions = readAll(client, SleepSessionRecord::class, range).filter { it.endTime >= start && it.endTime < end }
    if (sessions.isEmpty()) return

    var total = 0L
    val stages = HashMap<String, Long>()
    for (s in sessions) {
      if (s.stages.isEmpty()) {
        total += Duration.between(s.startTime, s.endTime).toMinutes()
        continue
      }
      for (st in s.stages) {
        val minutes = Duration.between(st.startTime, st.endTime).toMinutes()
        val name = when (st.stage) {
          SleepSessionRecord.STAGE_TYPE_DEEP -> "deep"
          SleepSessionRecord.STAGE_TYPE_REM -> "rem"
          SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> "light"
          SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
          SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> "awake"
          else -> continue
        }
        stages.merge(name, minutes, Long::plus)
        if (name != "awake") total += minutes
      }
    }
    json.put("sleep_min", total)
    for ((name, minutes) in stages) json.put("sleep_${name}_min", minutes)
    json.put("sleep_end", sessions.maxOf { it.endTime }.atZone(zone).toLocalTime().withSecond(0).withNano(0).toString())
  }

  private suspend fun calories(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject, total: Boolean, active: Boolean) {
    val metrics = buildSet {
      if (total) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
      if (active) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
    }
    if (metrics.isEmpty()) return
    val r = client.aggregate(AggregateRequest(metrics, range))
    if (total) r[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.let { json.put("calories_total", Math.round(it.inKilocalories)) }
    if (active) r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.let { json.put("calories_active", Math.round(it.inKilocalories)) }
  }

  /** Workout list plus the total active time. Times are epoch milliseconds. */
  private suspend fun workouts(client: HealthConnectClient, range: TimeRangeFilter, json: JSONObject) {
    val sessions = readAll(client, ExerciseSessionRecord::class, range)
    if (sessions.isEmpty()) return
    val list = JSONArray()
    var minutes = 0L
    for (s in sessions.sortedBy { it.startTime }) {
      minutes += Duration.between(s.startTime, s.endTime).toMinutes()
      list.put(
        JSONObject()
          .put("type", ExerciseSessionRecord.EXERCISE_TYPE_INT_TO_STRING_MAP[s.exerciseType] ?: "other_workout")
          .put("title", s.title ?: "")
          .put("start", s.startTime.toEpochMilli())
          .put("end", s.endTime.toEpochMilli())
      )
    }
    json.put("active_min", minutes)
    json.put("workouts", list)
  }
}
