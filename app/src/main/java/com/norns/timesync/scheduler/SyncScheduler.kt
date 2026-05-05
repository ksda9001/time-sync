package com.norns.timesync.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.norns.timesync.R
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.data.ScheduleMode
import com.norns.timesync.data.ScheduleState

class SyncScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    fun applySettings(preferences: AppPreferences) {
        if (preferences.scheduledSyncEnabled) {
            scheduleNextPeriodic(preferences, previousTriggerElapsedRealtime = 0L)
        } else {
            cancelPeriodic()
            preferences.currentScheduleMode = ScheduleMode.DISABLED
            preferences.nextScheduledAtMillis = 0L
        }
        if (!preferences.bootSyncEnabled) {
            cancelBootRetries()
        }
    }

    fun onBootCompleted(preferences: AppPreferences) {
        if (preferences.scheduledSyncEnabled) {
            scheduleNextPeriodic(preferences, previousTriggerElapsedRealtime = 0L)
        }
        if (preferences.bootSyncEnabled) {
            scheduleBootRetry(attempt = 0)
        }
    }

    fun onExactAlarmPermissionChanged(preferences: AppPreferences) {
        if (preferences.scheduledSyncEnabled) {
            scheduleNextPeriodic(preferences, previousTriggerElapsedRealtime = 0L)
        }
    }

    fun scheduleNextPeriodic(preferences: AppPreferences, previousTriggerElapsedRealtime: Long) {
        val intervalMillis = preferences.syncIntervalMinutes * 60_000L
        val nowElapsed = SystemClock.elapsedRealtime()
        var nextTrigger = if (previousTriggerElapsedRealtime > 0L) {
            previousTriggerElapsedRealtime + intervalMillis
        } else {
            nowElapsed + intervalMillis
        }
        while (nextTrigger <= nowElapsed) {
            nextTrigger += intervalMillis
        }
        scheduleAlarm(
            pendingIntent = periodicPendingIntent(nextTrigger),
            triggerElapsedRealtime = nextTrigger,
            exact = canUseExactAlarms(),
        )
        preferences.currentScheduleMode = if (canUseExactAlarms()) ScheduleMode.EXACT else ScheduleMode.INEXACT
        preferences.nextScheduledAtMillis = estimateWallTime(nextTrigger)
    }

    fun scheduleBootRetry(attempt: Int) {
        if (attempt !in BOOT_RETRY_DELAYS_MILLIS.indices) {
            return
        }
        val delayMillis = BOOT_RETRY_DELAYS_MILLIS[attempt]
        val triggerElapsed = SystemClock.elapsedRealtime() + delayMillis
        scheduleAlarm(
            pendingIntent = bootRetryPendingIntent(attempt, triggerElapsed),
            triggerElapsedRealtime = triggerElapsed,
            exact = canUseExactAlarms(),
        )
    }

    fun cancelPeriodic() {
        alarmManager.cancel(periodicPendingIntent(0L))
    }

    fun cancelBootRetries() {
        BOOT_RETRY_DELAYS_MILLIS.indices.forEach { attempt ->
            alarmManager.cancel(bootRetryPendingIntent(attempt, 0L))
        }
    }

    fun scheduleState(preferences: AppPreferences): ScheduleState {
        return ScheduleState(
            periodicEnabled = preferences.scheduledSyncEnabled,
            bootSyncEnabled = preferences.bootSyncEnabled,
            mode = if (preferences.scheduledSyncEnabled) preferences.currentScheduleMode else ScheduleMode.DISABLED,
            nextTriggerAtMillis = preferences.nextScheduledAtMillis,
            exactPermissionGranted = canUseExactAlarms(),
        )
    }

    fun canUseExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            true
        } else {
            alarmManager.canScheduleExactAlarms()
        }
    }

    fun canRetryBootAttempt(nextAttempt: Int): Boolean {
        return nextAttempt in BOOT_RETRY_DELAYS_MILLIS.indices
    }

    private fun periodicPendingIntent(triggerElapsedRealtime: Long): PendingIntent {
        val intent = Intent(context, ExactSyncAlarmReceiver::class.java).apply {
            action = ACTION_PERIODIC_SYNC
            putExtra(EXTRA_REASON, context.getString(R.string.reason_periodic_sync))
            putExtra(EXTRA_IS_PERIODIC, true)
            putExtra(EXTRA_TRIGGER_ELAPSED_REALTIME, triggerElapsedRealtime)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_PERIODIC,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun bootRetryPendingIntent(attempt: Int, triggerElapsedRealtime: Long): PendingIntent {
        val intent = Intent(context, ExactSyncAlarmReceiver::class.java).apply {
            action = ACTION_BOOT_RETRY_SYNC
            putExtra(EXTRA_REASON, if (attempt == 0) context.getString(R.string.reason_boot_sync) else context.getString(R.string.reason_boot_retry_sync))
            putExtra(EXTRA_IS_PERIODIC, false)
            putExtra(EXTRA_BOOT_ATTEMPT, attempt)
            putExtra(EXTRA_TRIGGER_ELAPSED_REALTIME, triggerElapsedRealtime)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_BOOT_BASE + attempt,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun scheduleAlarm(pendingIntent: PendingIntent, triggerElapsedRealtime: Long, exact: Boolean) {
        if (exact) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerElapsedRealtime,
                pendingIntent,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerElapsedRealtime,
                pendingIntent,
            )
        }
    }

    private fun estimateWallTime(triggerElapsedRealtime: Long): Long {
        val remaining = triggerElapsedRealtime - SystemClock.elapsedRealtime()
        return System.currentTimeMillis() + remaining.coerceAtLeast(0L)
    }

    companion object {
        const val ACTION_PERIODIC_SYNC = "com.norns.timesync.action.PERIODIC_SYNC"
        const val ACTION_BOOT_RETRY_SYNC = "com.norns.timesync.action.BOOT_RETRY_SYNC"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_IS_PERIODIC = "extra_is_periodic"
        const val EXTRA_BOOT_ATTEMPT = "extra_boot_attempt"
        const val EXTRA_TRIGGER_ELAPSED_REALTIME = "extra_trigger_elapsed_realtime"

        private const val REQUEST_CODE_PERIODIC = 1001
        private const val REQUEST_CODE_BOOT_BASE = 1100
        private val BOOT_RETRY_DELAYS_MILLIS = longArrayOf(20_000L, 120_000L, 300_000L, 600_000L, 900_000L, 1_800_000L)
    }
}
