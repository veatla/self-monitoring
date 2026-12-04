package com.dadada.self_monitoring

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dadada.self_monitoring.data.ServerError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Sends the day report (day state, weight, comment, steps) to the server.
 * On failure it shows a notification and retries; `quiet` runs stay silent so a
 * missing network does not nag.
 */
class ReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    val context = applicationContext
    val quiet = inputData.getBoolean(KEY_QUIET, false)
    Notifications.ensureChannels(context)

    StepsReader.syncRecentSteps(context)
    HealthReader.syncRecent(context, force = true)
    try {
      if (context.app.syncNow()) {
        Notifications.cancelFailure(context)
      } else if (!quiet) {
        Notifications.showFailure(context, "Вы не вошли на сервер синхронизации")
      }
      Result.success()
    } catch (e: ServerError) {
      // The first failure is usually a network switch (Wi-Fi to mobile data): retry
      // silently and only complain when the next attempt also fails.
      if (!quiet && runAttemptCount >= 1) Notifications.showFailure(context, e.message!!)
      if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
    }
  }

  companion object {
    private const val KEY_QUIET = "quiet"
    private const val UNIQUE_NAME = "day-report"
    private const val MAX_ATTEMPTS = 8

    fun enqueue(context: Context, quiet: Boolean) {
      val request = OneTimeWorkRequestBuilder<ReportWorker>()
        .setInputData(workDataOf(KEY_QUIET to quiet))
        // Wait for a connection instead of failing at once (and nagging) without one.
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
        .build()
      // A loud request must not be dropped because a quiet one is already queued.
      val policy = if (quiet) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
      WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, policy, request)
    }
  }
}
