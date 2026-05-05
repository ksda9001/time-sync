package com.norns.timesync.sync

import android.content.Context
import androidx.annotation.StringRes
import com.norns.timesync.R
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
                message = text(
                    R.string.template_action_failed,
                    reasonLabel,
                    error.message ?: text(R.string.error_network_time_sample_failed),
                ),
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
                    SyncOutcome.BACKEND_UNAVAILABLE -> text(R.string.template_action_failed, reasonLabel, text(R.string.error_shizuku_not_running))
                    SyncOutcome.PERMISSION_MISSING -> text(R.string.template_action_failed, reasonLabel, text(R.string.error_shizuku_permission_missing))
                    else -> text(R.string.template_action_failed, reasonLabel, text(R.string.error_unknown))
                },
            )
        }

        return try {
            val applied = ShizukuManager.setSystemTime(context, sample.referenceTimeMillis, sample.referenceElapsedRealtimeMillis)
            if (applied) {
                SyncResult(sample, SyncOutcome.SUCCESS, text(R.string.template_action_complete, reasonLabel))
            } else {
                SyncResult(
                    sample,
                    SyncOutcome.SYSTEM_REJECTED,
                    text(R.string.template_action_failed, reasonLabel, text(R.string.error_system_rejected_set_time)),
                )
            }
        } catch (error: Throwable) {
            SyncResult(
                sample,
                SyncOutcome.INTERNAL_ERROR,
                text(R.string.template_action_failed, reasonLabel, error.message ?: text(R.string.error_internal)),
            )
        }
    }

    suspend fun applySystemNtpServer(serverSpec: String, interactivePermission: Boolean): OperationResult {
        val normalized = NtpServerSpecParser.normalizeOrDefault(serverSpec, preferences.serverSpec)
        preferences.serverSpec = normalized
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return permissionFailureResult(R.string.action_override_system_ntp)
        }
        return runCatching {
            val success = ShizukuManager.setNtpServer(context, normalized)
            if (success) {
                preferences.cachedSystemNtpOverride = normalized
                ShizukuManager.refreshNetworkTime(context)
                OperationResult(true, text(R.string.message_system_ntp_updated))
            } else {
                OperationResult(false, text(R.string.error_system_rejected_write_ntp))
            }
        }.getOrElse { error ->
            OperationResult(false, error.message ?: text(R.string.template_action_failed, text(R.string.action_override_system_ntp), text(R.string.error_internal)))
        }
    }

    suspend fun restoreSystemNtpServer(interactivePermission: Boolean): OperationResult {
        if (!ShizukuManager.ensurePermission(interactivePermission)) {
            return permissionFailureResult(R.string.action_restore_system_ntp)
        }
        return runCatching {
            val success = ShizukuManager.restoreNtpServer(context)
            if (success) {
                preferences.cachedSystemNtpOverride = ""
                ShizukuManager.refreshNetworkTime(context)
                OperationResult(true, text(R.string.message_system_ntp_restored))
            } else {
                OperationResult(false, text(R.string.error_system_rejected_restore_ntp))
            }
        }.getOrElse { error ->
            OperationResult(false, error.message ?: text(R.string.template_action_failed, text(R.string.action_restore_system_ntp), text(R.string.error_internal)))
        }
    }

    private fun permissionFailureResult(@StringRes actionLabelRes: Int): OperationResult {
        val actionLabel = text(actionLabelRes)
        val message = if (!ShizukuManager.status().binderAlive) {
            text(R.string.template_action_failed, actionLabel, text(R.string.error_shizuku_not_running))
        } else {
            text(R.string.template_action_failed, actionLabel, text(R.string.error_shizuku_permission_missing))
        }
        return OperationResult(false, message)
    }

    private fun text(@StringRes resId: Int, vararg args: Any): String {
        return context.getString(resId, *args)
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
