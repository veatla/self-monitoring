package com.dadada.self_monitoring

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Reads daily step totals from Health Connect and stores them through Rust. */
object StepsReader {
  val PERMISSIONS = setOf(HealthPermission.getReadPermission(StepsRecord::class))

  fun isAvailable(context: Context): Boolean =
    HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  /**
   * Saves step totals for today and the previous days. Best effort: without
   * Health Connect or the permission (also in the background) it does nothing.
   * Returns the number of days stored.
   */
  suspend fun syncRecentSteps(context: Context, days: Int = 7): Int {
    if (!isAvailable(context)) return 0
    return try {
      val client = HealthConnectClient.getOrCreate(context)
      if (!client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)) return 0
      val zone = ZoneId.systemDefault()
      val dir = NativeBridge.dataDir(context)
      var stored = 0
      for (i in 0 until days) {
        val date = LocalDate.now(zone).minusDays(i.toLong())
        val start = date.atStartOfDay(zone).toInstant()
        val end = if (i == 0) Instant.now() else date.plusDays(1).atStartOfDay(zone).toInstant()
        val result = client.aggregate(
          AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, end))
        )
        val steps = result[StepsRecord.COUNT_TOTAL] ?: 0L
        if (steps > 0) {
          NativeBridge.saveSteps(dir, date.toString(), steps)
          stored++
        }
      }
      stored
    } catch (_: Exception) {
      0
    }
  }
}
