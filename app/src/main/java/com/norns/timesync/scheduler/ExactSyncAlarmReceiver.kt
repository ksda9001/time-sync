package com.norns.timesync.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.norns.timesync.R
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.sync.TimeSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ExactSyncAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        val wakeLock = acquireWakeLock(appContext)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val preferences = AppPreferences(appContext)
                val scheduler = SyncScheduler(appContext)
                val repository = TimeSyncRepository(appContext)
                val reason = intent?.getStringExtra(SyncScheduler.EXTRA_REASON) ?: appContext.getString(R.string.reason_background_sync)
                val isPeriodic = intent?.getBooleanExtra(SyncScheduler.EXTRA_IS_PERIODIC, false) ?: false
                val bootAttempt = intent?.getIntExtra(SyncScheduler.EXTRA_BOOT_ATTEMPT, 0) ?: 0
                val triggerElapsed = intent?.getLongExtra(SyncScheduler.EXTRA_TRIGGER_ELAPSED_REALTIME, 0L) ?: 0L

                if (isPeriodic && preferences.scheduledSyncEnabled) {
                    scheduler.scheduleNextPeriodic(preferences, triggerElapsed)
                }

                val result = repository.performScheduledSync(reason, isPeriodic, bootAttempt)
                if (!isPeriodic && preferences.bootSyncEnabled && result.retryable && scheduler.canRetryBootAttempt(bootAttempt + 1)) {
                    scheduler.scheduleBootRetry(bootAttempt + 1)
                }
            } finally {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }

    private fun acquireWakeLock(context: Context): PowerManager.WakeLock? {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return null
        return powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "${context.packageName}:syncAlarm").apply {
            setReferenceCounted(false)
            acquire(20_000L)
        }
    }
}
