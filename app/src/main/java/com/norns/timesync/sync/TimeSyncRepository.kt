package com.norns.timesync.sync

import android.content.Context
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

    suspend fun measureNow(reasonLabel: String = "手动采样"): MeasureResult {
        return try {
            val sample = coordinator.measure(preferences.serverSpec)
            appendLog(
                action = ACTION_SAMPLE,
                success = true,
                reason = reasonLabel,
                serverLabel = sample.serverLabel,
                offsetMillis = sample.offsetMillis,
                roundTripMillis = sample.roundTripMillis,
                message = "$reasonLabel 完成",
            )
            MeasureResult(sample, "$reasonLabel 完成")
        } catch (error: Throwable) {
            appendLog(
                action = ACTION_SAMPLE,
                success = false,
                reason = reasonLabel,
                serverLabel = preferences.serverSpec,
                offsetMillis = null,
                roundTripMillis = null,
                message = "$reasonLabel 失败：${error.message ?: "NTP 采样失败"}",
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
            reason = "系统 NTP 覆写",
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
            reason = "系统 NTP 还原",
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
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            val message = if (!ShizukuManager.status().binderAlive) {
                "刷新系统网络时间失败：Shizuku 或 Sui 未运行"
            } else {
                "刷新系统网络时间失败：缺少 Shizuku 权限"
            }
            appendLog(ACTION_SYSTEM_REFRESH, false, "系统网络时间刷新", preferences.serverSpec, null, null, message)
            return SyncCoordinator.OperationResult(false, message)
        }
        return runCatching {
            val success = ShizukuManager.refreshNetworkTime(appContext)
            val message = if (success) "已请求系统立即刷新网络时间" else "系统拒绝刷新网络时间"
            appendLog(ACTION_SYSTEM_REFRESH, success, "系统网络时间刷新", preferences.serverSpec, null, null, message)
            if (success) {
                refreshSystemNtpState(interactivePermission = false)
            }
            SyncCoordinator.OperationResult(success, message)
        }.getOrElse { error ->
            val message = error.message ?: "刷新系统网络时间失败"
            appendLog(ACTION_SYSTEM_REFRESH, false, "系统网络时间刷新", preferences.serverSpec, null, null, message)
            SyncCoordinator.OperationResult(false, message)
        }
    }

    suspend fun refreshSystemNtpState(interactivePermission: Boolean): SystemNtpState {
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return cachedSystemNtpState() ?: SystemNtpState.unavailable("当前无法读取系统 NTP 详情。请先启动并授权 Shizuku。")
        }
        return runCatching {
            val overrideSpec = ShizukuManager.getCurrentNtpServerOverride(appContext)
            val timeoutRaw = ShizukuManager.getGlobalSetting(appContext, "ntp_timeout")
            val autoTimeRaw = ShizukuManager.getGlobalSetting(appContext, "auto_time")
            val dump = ShizukuManager.dumpNetworkTimeService(appContext)
            val state = SystemNtpState.fromPrivilegedSnapshot(overrideSpec, timeoutRaw, autoTimeRaw, dump)
            preferences.cachedSystemNtpOverride = overrideSpec
            preferences.cachedSystemNtpStateJson = state.toJsonString()
            state
        }.getOrElse { error ->
            cachedSystemNtpState() ?: SystemNtpState.unavailable(error.message ?: "读取系统 NTP 状态失败")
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