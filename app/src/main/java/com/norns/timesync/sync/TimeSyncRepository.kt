package com.norns.timesync.sync

import android.content.Context
import androidx.annotation.StringRes
import com.norns.timesync.R
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.data.NtpPreset
import com.norns.timesync.data.NtpPresets
import com.norns.timesync.data.ScheduleState
import com.norns.timesync.data.SyncLogEntry
import com.norns.timesync.data.SystemNtpState
import com.norns.timesync.ntp.NtpSample
import com.norns.timesync.scheduler.SyncScheduler
import com.norns.timesync.shizuku.ShizukuManager

class TimeSyncRepository(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = AppPreferences(appContext)
    private val coordinator = SyncCoordinator(appContext, preferences)
    private val scheduler = SyncScheduler(appContext)

    fun currentServerSpec(): String = preferences.serverSpec

    fun updateServerSpec(serverSpec: String) {
        preferences.serverSpec = serverSpec
    }

    fun presets(): List<NtpPreset> = NtpPresets.defaults

    fun bootSyncEnabled(): Boolean = preferences.bootSyncEnabled

    fun scheduledSyncEnabled(): Boolean = preferences.scheduledSyncEnabled

    fun syncIntervalMinutes(): Int = preferences.syncIntervalMinutes

    fun updateBootSyncEnabled(enabled: Boolean) {
        preferences.bootSyncEnabled = enabled
        scheduler.applySettings(preferences)
    }

    fun updateScheduledSyncEnabled(enabled: Boolean) {
        preferences.scheduledSyncEnabled = enabled
        scheduler.applySettings(preferences)
    }

    fun updateIntervalMinutes(intervalMinutes: Int) {
        preferences.syncIntervalMinutes = intervalMinutes
        scheduler.applySettings(preferences)
    }

    fun scheduleState(): ScheduleState = scheduler.scheduleState(preferences)

    fun logs(limit: Int = 20): List<SyncLogEntry> = preferences.readLogs(limit)

    fun chartHistory(limit: Int = AppPreferences.DEFAULT_CHART_ENTRIES): List<SyncLogEntry> = preferences.readChartHistory(limit)

    fun lastRun(): AppPreferences.LastRun = preferences.readLastRun()

    suspend fun measureNow(reasonLabel: String = text(R.string.reason_manual_sample)): MeasureResult {
        return try {
            val sample = coordinator.measure(preferences.serverSpec)
            val message = text(R.string.template_action_complete, reasonLabel)
            appendLog(
                action = ACTION_SAMPLE,
                success = true,
                reason = reasonLabel,
                serverLabel = sample.serverLabel,
                offsetMillis = sample.offsetMillis,
                roundTripMillis = sample.roundTripMillis,
                message = message,
            )
            MeasureResult(sample, message)
        } catch (error: Throwable) {
            appendLog(
                action = ACTION_SAMPLE,
                success = false,
                reason = reasonLabel,
                serverLabel = preferences.serverSpec,
                offsetMillis = null,
                roundTripMillis = null,
                message = text(
                    R.string.template_action_failed,
                    reasonLabel,
                    error.message ?: text(R.string.error_ntp_measure_failed),
                ),
            )
            throw error
        }
    }

    suspend fun syncNow(reasonLabel: String, interactivePermission: Boolean): SyncCoordinator.SyncResult {
        val result = coordinator.syncNow(preferences.serverSpec, interactivePermission, reasonLabel)
        recordSyncResult(ACTION_SYNC, reasonLabel, result)
        return result
    }

    suspend fun performScheduledSync(reasonLabel: String, isPeriodic: Boolean, bootAttempt: Int): ScheduledExecutionResult {
        val result = coordinator.syncNow(preferences.serverSpec, interactivePermission = false, reasonLabel = reasonLabel)
        recordSyncResult(if (isPeriodic) ACTION_PERIODIC_SYNC else ACTION_BOOT_SYNC, reasonLabel, result)
        val retryable = !isPeriodic && result.retryable && bootAttempt >= 0
        return ScheduledExecutionResult(
            success = result.applied,
            retryable = retryable,
            message = result.message,
        )
    }

    suspend fun applySystemNtpOverride(interactivePermission: Boolean): SyncCoordinator.OperationResult {
        val result = coordinator.applySystemNtpServer(preferences.serverSpec, interactivePermission)
        appendLog(
            action = ACTION_APPLY_SYSTEM_NTP,
            success = result.success,
            reason = text(R.string.reason_system_ntp_override),
            serverLabel = preferences.serverSpec,
            offsetMillis = null,
            roundTripMillis = null,
            message = result.message,
        )
        if (result.success) {
            refreshSystemNtpState(interactivePermission = false)
        }
        return result
    }

    suspend fun restoreSystemNtpOverride(interactivePermission: Boolean): SyncCoordinator.OperationResult {
        val result = coordinator.restoreSystemNtpServer(interactivePermission)
        appendLog(
            action = ACTION_RESTORE_SYSTEM_NTP,
            success = result.success,
            reason = text(R.string.reason_system_ntp_restore),
            serverLabel = preferences.serverSpec,
            offsetMillis = null,
            roundTripMillis = null,
            message = result.message,
        )
        if (result.success) {
            refreshSystemNtpState(interactivePermission = false)
        }
        return result
    }

    suspend fun refreshSystemNetworkTime(interactivePermission: Boolean): SyncCoordinator.OperationResult {
        val reason = text(R.string.reason_system_network_refresh)
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            val message = if (!ShizukuManager.status().binderAlive) {
                text(R.string.template_action_failed, reason, text(R.string.error_shizuku_not_running))
            } else {
                text(R.string.template_action_failed, reason, text(R.string.error_shizuku_permission_missing))
            }
            appendLog(ACTION_SYSTEM_REFRESH, false, reason, preferences.serverSpec, null, null, message)
            return SyncCoordinator.OperationResult(false, message)
        }
        return runCatching {
            val success = ShizukuManager.refreshNetworkTime(appContext)
            val message = if (success) {
                text(R.string.message_requested_system_network_time_refresh)
            } else {
                text(R.string.error_system_rejected_refresh_network_time)
            }
            appendLog(ACTION_SYSTEM_REFRESH, success, reason, preferences.serverSpec, null, null, message)
            if (success) {
                refreshSystemNtpState(interactivePermission = false)
            }
            SyncCoordinator.OperationResult(success, message)
        }.getOrElse { error ->
            val message = error.message ?: text(R.string.error_refresh_system_network_time_failed)
            appendLog(ACTION_SYSTEM_REFRESH, false, reason, preferences.serverSpec, null, null, message)
            SyncCoordinator.OperationResult(false, message)
        }
    }

    suspend fun refreshSystemNtpState(interactivePermission: Boolean): SystemNtpState {
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return cachedSystemNtpState() ?: SystemNtpState.unavailable(appContext, text(R.string.error_read_system_ntp_unavailable))
        }
        return runCatching {
            val overrideSpec = ShizukuManager.getCurrentNtpServerOverride(appContext)
            val timeoutRaw = ShizukuManager.getGlobalSetting(appContext, "ntp_timeout")
            val autoTimeRaw = ShizukuManager.getGlobalSetting(appContext, "auto_time")
            val dump = ShizukuManager.dumpNetworkTimeService(appContext)
            val state = SystemNtpState.fromPrivilegedSnapshot(appContext, overrideSpec, timeoutRaw, autoTimeRaw, dump)
            preferences.cachedSystemNtpOverride = overrideSpec
            preferences.cachedSystemNtpStateJson = state.toJsonString()
            state
        }.getOrElse { error ->
            cachedSystemNtpState() ?: SystemNtpState.unavailable(appContext, error.message ?: text(R.string.error_read_system_ntp_failed))
        }
    }

    fun cachedSystemNtpState(): SystemNtpState? {
        return SystemNtpState.fromCached(preferences.cachedSystemNtpStateJson)
    }

    private fun recordSyncResult(action: String, reasonLabel: String, result: SyncCoordinator.SyncResult) {
        if (result.sample != null) {
            preferences.saveLastRun(
                message = result.message,
                timestampMillis = System.currentTimeMillis(),
                offsetMillis = result.sample.offsetMillis,
                roundTripMillis = result.sample.roundTripMillis,
                serverLabel = result.sample.serverLabel,
            )
        } else {
            preferences.saveLastRun(
                message = result.message,
                timestampMillis = System.currentTimeMillis(),
                offsetMillis = null,
                roundTripMillis = null,
                serverLabel = preferences.serverSpec,
            )
        }
        appendLog(
            action = action,
            success = result.applied,
            reason = reasonLabel,
            serverLabel = result.sample?.serverLabel ?: preferences.serverSpec,
            offsetMillis = result.sample?.offsetMillis,
            roundTripMillis = result.sample?.roundTripMillis,
            message = result.message,
        )
    }

    private fun appendLog(
        action: String,
        success: Boolean,
        reason: String,
        serverLabel: String,
        offsetMillis: Double?,
        roundTripMillis: Double?,
        message: String,
    ) {
        preferences.appendLog(
            SyncLogEntry(
                timestampMillis = System.currentTimeMillis(),
                action = action,
                success = success,
                reason = reason,
                serverLabel = serverLabel,
                offsetMillis = offsetMillis,
                roundTripMillis = roundTripMillis,
                message = message,
            ),
        )
    }

    private fun text(@StringRes resId: Int, vararg args: Any): String {
        return appContext.getString(resId, *args)
    }

    data class MeasureResult(
        val sample: NtpSample,
        val message: String,
    )

    data class ScheduledExecutionResult(
        val success: Boolean,
        val retryable: Boolean,
        val message: String,
    )

    companion object {
        const val ACTION_SAMPLE = "sample"
        const val ACTION_SYNC = "sync"
        const val ACTION_PERIODIC_SYNC = "periodic_sync"
        const val ACTION_BOOT_SYNC = "boot_sync"
        const val ACTION_APPLY_SYSTEM_NTP = "apply_system_ntp"
        const val ACTION_RESTORE_SYSTEM_NTP = "restore_system_ntp"
        const val ACTION_SYSTEM_REFRESH = "system_refresh"
    }
}
