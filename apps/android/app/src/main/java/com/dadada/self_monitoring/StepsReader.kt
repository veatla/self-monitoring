package com.dadada.self_monitoring

import android.content.Context
import com.dadada.self_monitoring.data.Db
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Reads daily step totals from Health Connect and stores them. */
object StepsReader {
  val PERMISSIONS = setOf(HealthPermission.getReadPermission(StepsRecord::class))

  fun isAvailable(context: Context): Boolean =
    HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  /**
   * Saves step totals for today and the previous days. Best effort, but the
   * outcome is stored as a status line (`steps_status`) so the app can tell why
   * nothing arrived. Returns the number of days stored.
   */
  suspend fun syncRecentSteps(context: Context, days: Int = 7): Int {
    val db = context.app.db
    if (!isAvailable(context)) {
      return fail(db, "Health Connect недоступен: установите или обновите приложение Health Connect")
    }
    return try {
      val client = HealthConnectClient.getOrCreate(context)
      if (!client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)) {
        return fail(db, "Нет доступа к шагам: Health Connect → Разрешения приложений → Self Monitoring → Шаги")
      }
      val zone = ZoneId.systemDefault()
      var stored = 0
      var todaySteps = 0L
      for (i in 0 until days) {
        val date = LocalDate.now(zone).minusDays(i.toLong())
        val start = date.atStartOfDay(zone).toInstant()
        val end = if (i == 0) Instant.now() else date.plusDays(1).atStartOfDay(zone).toInstant()
        val result = client.aggregate(
          AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, end))
        )
        val steps = result[StepsRecord.COUNT_TOTAL] ?: 0L
        if (i == 0) todaySteps = steps
        if (steps > 0) {
          db.saveLocalSteps(date.toString(), steps)
          stored++
        }
      }
      db.setMeta(
        "steps_status",
        if (stored == 0) "Health Connect не вернул шаги за последние $days дн.: проверьте, что шагомер пишет в Health Connect"
        else if (todaySteps == 0L) "Шагов за сегодня в Health Connect пока нет"
        else ""
      )
      stored
    } catch (e: Exception) {
      Log.e("ControlMyself", "reading steps failed", e)
      fail(db, "Не удалось прочитать шаги: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
    }
  }

  private fun fail(db: Db, message: String): Int {
    Log.w("ControlMyself", message)
    db.setMeta("steps_status", message)
    return 0
  }
}
