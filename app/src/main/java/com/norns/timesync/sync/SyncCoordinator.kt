package com.norns.timesync.sync

import android.content.Context
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.ntp.HighPrecisionNtpClient
import com.norns.timesync.ntp.NtpSample
import com.norns.timesync.ntp.NtpServerSpecParser
import com.norns.timesync.shizuku.ShizukuManager

class SyncCoordinator(
    private val context: Context,
    private val preferences: AppPreferences,
) {

    private val ntpClient = HighPrecisionNtpClient(sampleCount = 5)

    suspend fun measure(serverSpec: String = preferences.serverSpec): NtpSample {
        val normalized = NtpServerSpecParser.normalizeOrDefault(serverSpec, preferences.serverSpec)
        preferences.serverSpec = normalized
        return ntpClient.sample(normalized)
    }

    suspend fun syncNow(serverSpec: String, interactivePermission: Boolean, reasonLabel: String): SyncResult {
        val normalized = NtpServerSpecParser.normalizeOrDefault(serverSpec, preferences.serverSpec)
        preferences.serverSpec = normalized
        val sample = try {
            measure(normalized)
        } catch (error: Throwable) {
            return SyncResult(
                sample = null,
                outcome = SyncOutcome.NETWORK_ERROR,
                message = "$reasonLabel 失败：${error.message ?: "网络时间采样失败"}",
            )
        }

        val permissionGranted = ShizukuManager.ensurePermission(interactivePermission)
        if (!permissionGranted) {
            val outcome = when {
                !ShizukuManager.status().binderAlive -> SyncOutcome.BACKEND_UNAVAILABLE
                else -> SyncOutcome.PERMISSION_MISSING
            }
            return SyncResult(
                sample = sample,
                outcome = outcome,
                message = when (outcome) {
                    SyncOutcome.BACKEND_UNAVAILABLE -> "$reasonLabel 失败：Shizuku 或 Sui 未运行"
                    SyncOutcome.PERMISSION_MISSING -> "$reasonLabel 失败：缺少 Shizuku 权限"
                    else -> "$reasonLabel 失败"
                },
            )
        }

        return try {
            val applied = ShizukuManager.setSystemTime(context, sample.referenceTimeMillis, sample.referenceElapsedRealtimeMillis)
            if (applied) {
                SyncResult(sample, SyncOutcome.SUCCESS, "$reasonLabel 成功")
            } else {
                SyncResult(sample, SyncOutcome.SYSTEM_REJECTED, "$reasonLabel 失败：系统拒绝设置时间")
            }
        } catch (error: Throwable) {
            SyncResult(sample, SyncOutcome.INTERNAL_ERROR, "$reasonLabel 失败：${error.message ?: "内部错误"}")
        }
    }

    suspend fun applySystemNtpServer(serverSpec: String, interactivePermission: Boolean): OperationResult {
        val normalized = NtpServerSpecParser.normalizeOrDefault(serverSpec, preferences.serverSpec)
        preferences.serverSpec = normalized
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return permissionFailureResult("改写系统 NTP")
        }
        return runCatching {
            val success = ShizukuManager.setNtpServer(context, normalized)
            if (success) {
                preferences.cachedSystemNtpOverride = normalized
                ShizukuManager.refreshNetworkTime(context)
                OperationResult(true, "系统 NTP 服务器已更新")
            } else {
                OperationResult(false, "系统拒绝写入 NTP 配置")
            }
        }.getOrElse { error ->
            OperationResult(false, error.message ?: "改写系统 NTP 失败")
        }
    }

    suspend fun restoreSystemNtpServer(interactivePermission: Boolean): OperationResult {
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return permissionFailureResult("还原默认 NTP")
        }
        return runCatching {
            val success = ShizukuManager.restoreNtpServer(context)
            if (success) {
                preferences.cachedSystemNtpOverride = ""
                ShizukuManager.refreshNetworkTime(context)
                OperationResult(true, "系统 NTP 已还原为 ROM 默认配置")
            } else {
                OperationResult(false, "系统拒绝还原 NTP 配置")
            }
        }.getOrElse { error ->
            OperationResult(false, error.message ?: "还原默认 NTP 失败")
        }
    }

    private fun permissionFailureResult(actionLabel: String): OperationResult {
        val message = if (!ShizukuManager.status().binderAlive) {
            "$actionLabel 失败：Shizuku 或 Sui 未运行"
        } else {
            "$actionLabel 失败：缺少 Shizuku 权限"
        }
        return OperationResult(false, message)
    }

    data class SyncResult(
        val sample: NtpSample?,
        val outcome: SyncOutcome,
        val message: String,
    ) {
        val applied: Boolean
            get() = outcome == SyncOutcome.SUCCESS

        val retryable: Boolean
            get() = outcome == SyncOutcome.NETWORK_ERROR || outcome == SyncOutcome.BACKEND_UNAVAILABLE || outcome == SyncOutcome.PERMISSION_MISSING
    }

    data class OperationResult(
        val success: Boolean,
        val message: String,
    )

    enum class SyncOutcome {
        SUCCESS,
        BACKEND_UNAVAILABLE,
        PERMISSION_MISSING,
        NETWORK_ERROR,
        SYSTEM_REJECTED,
        INTERNAL_ERROR,
    }
}