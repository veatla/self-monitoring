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

  /** Day metrics for today and the previous days. Returns the number of days stored. */
  suspend fun syncRecent(context: Context, days: Int = 7): Int {
    val dir = NativeBridge.dataDir(context)
    if (!StepsReader.isAvailable(context)) return 0
    return try {
      val client = HealthConnectClient.getOrCreate(context)
      val granted = client.permissionController.getGrantedPermissions()
      val can = { type: KClass<out Record> -> HealthPermission.getReadPermission(type) in granted }
      val missing = TYPES.filterNot(can).map { it.simpleName!!.removeSuffix("Record") }
      NativeBridge.setMeta(
        dir,
        "health_status",
        if (missing.isEmpty()) "" else "Нет доступа к данным: ${missing.joinToString(", ")}. Health Connect → Разрешения приложений → Self Monitoring"
      )

      val zone = ZoneId.systemDefault()
      var stored = 0
      for (i in 0 until days) {
        val date = LocalDate.now(zone).minusDays(i.toLong())
        val start = date.atStartOfDay(zone).toInstant()
        val end = if (i == 0) Instant.now() else date.plusDays(1).atStartOfDay(zone).toInstant()
        val range = TimeRangeFilter.between(start, end)
        val json = JSONObject()

        if (can(HeartRateRecord::class)) heartRate(client, range, json)
        if (can(OxygenSaturationRecord::class)) oxygen(client, range, json)
        if (can(BloodPressureRecord::class)) bloodPressure(client, range, json)
        if (can(WeightRecord::class)) weight(client, range, json)
        if (can(SleepSessionRecord::class)) sleep(client, start, end, zone, json)
        calories(client, range, json, can(TotalCaloriesBurnedRecord::class), can(ActiveCaloriesBurnedRecord::class))
        if (can(ExerciseSessionRecord::class)) workouts(client, range, json)

        if (json.length() > 0) {
          NativeBridge.saveHealth(dir, date.toString(), json.toString())
          stored++
        }
      }
      stored
    } catch (e: Exception) {
      Log.e("ControlMyself", "reading health data failed", e)
      NativeBridge.setMeta(dir, "health_status", "Не удалось прочитать данные здоровья: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
      0
    }
  }

  /** Reads all pages of a record type in the range. */
  private suspend fun <T : Record> readAll(client: HealthConnectClient, type: KClass<T>, range: TimeRangeFilter): List<T> {
    val out = ArrayList<T>()
    var token: String? = null
    do {
      val resp = client.readRecords(ReadRecordsRequest(type, range, pageSize = 1000, pageToken = token))
      out += resp.records
      token = resp.pageToken
    } while (token != null)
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
