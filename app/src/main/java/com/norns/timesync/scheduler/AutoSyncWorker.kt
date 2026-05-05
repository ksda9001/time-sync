package com.norns.timesync.scheduler

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.sync.SyncCoordinator
import java.util.concurrent.TimeUnit

class AutoSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val preferences = AppPreferences(applicationContext)
        val coordinator = SyncCoordinator(applicationContext, preferences)
        val reason = inputData.getString(KEY_REASON) ?: "后台同步"
        return try {
            val result = coordinator.syncNow(preferences.serverSpec, interactivePermission = false, reasonLabel = reason)
            if (result.applied) {
                Result.success()
            } else {
                Result.failure()
            }
        } catch (error: Throwable) {
            preferences.saveLastRun(
                message = "$reason 失败：${error.message ?: "unknown error"}",
                timestampMillis = System.currentTimeMillis(),
                offsetMillis = null,
                roundTripMillis = null,
                serverLabel = preferences.serverSpec,
            )
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK_NAME = "time-sync-periodic"
        const val KEY_REASON = "reason"

        fun enqueueImmediate(context: Context, reason: String) {
            val request = OneTimeWorkRequestBuilder<AutoSyncWorker>()
                .setConstraints(networkConstraint())
                .setInputData(workDataOf(KEY_REASON to reason))
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }

        fun schedulePeriodic(context: Context, intervalMinutes: Int) {
            val request = PeriodicWorkRequestBuilder<AutoSyncWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(networkConstraint())
                .setInputData(workDataOf(KEY_REASON to "定时同步"))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        }

        private fun networkConstraint(): Constraints {
            return Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        }
    }
}
