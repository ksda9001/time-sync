package com.norns.timesync.ui

import android.content.Context
import com.norns.timesync.R
import com.norns.timesync.data.ScheduleMode
import com.norns.timesync.data.ScheduleState
import com.norns.timesync.data.SyncLogEntry
import com.norns.timesync.ntp.NtpSample
import com.norns.timesync.shizuku.ShizukuManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UiFormatters {

    private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val shortTimeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun formatDateTime(timestampMillis: Long): String {
        return dateTimeFormat.format(Date(timestampMillis))
    }

    fun formatShortTime(timestampMillis: Long): String {
        return shortTimeFormat.format(Date(timestampMillis))
    }

    fun formatOffset(offsetMillis: Double?): String {
        return offsetMillis?.let { String.format(Locale.getDefault(), "%+.1f ms", it) } ?: "--"
    }

    fun formatRtt(roundTripMillis: Double?): String {
        return roundTripMillis?.let { String.format(Locale.getDefault(), "%.1f ms", it) } ?: "--"
    }

    fun intervalLabel(context: Context, minutes: Int): String {
        return when {
            minutes < 60 -> context.getString(R.string.template_interval_minutes, minutes)
            minutes % 60 == 0 -> context.getString(R.string.template_interval_hours, minutes / 60)
            else -> context.getString(R.string.template_interval_minutes, minutes)
        }
    }

    fun shizukuStatusLabel(context: Context, status: ShizukuManager.Status): String {
        return when {
            !status.binderAlive -> context.getString(R.string.status_not_running)
            !status.permissionGranted -> context.getString(R.string.status_waiting_permission)
            status.backendUid == 0 -> context.getString(R.string.status_root_backend)
            status.backendUid == 2_000 -> context.getString(R.string.status_shell_backend)
            status.backendUid != null -> context.getString(R.string.template_status_uid, status.backendUid)
            else -> context.getString(R.string.status_connected)
        }
    }

    fun shizukuDetail(context: Context, status: ShizukuManager.Status): String {
        return when {
            !status.binderAlive -> context.getString(R.string.shizuku_detail_not_running)
            !status.permissionGranted -> context.getString(R.string.shizuku_detail_permission_missing)
            status.backendUid == 0 -> context.getString(R.string.shizuku_detail_root_backend)
            status.backendUid == 2_000 -> context.getString(R.string.shizuku_detail_shell_backend)
            else -> context.getString(R.string.template_backend_uid, status.backendUid?.toString() ?: context.getString(R.string.label_unknown))
        }
    }

    fun shizukuChipColor(status: ShizukuManager.Status): Int {
        return when {
            !status.binderAlive -> R.color.glass_warning
            !status.permissionGranted -> R.color.glass_sun
            else -> R.color.glass_cyan
        }
    }

    fun scheduleSummary(context: Context, state: ScheduleState): String {
        if (!state.periodicEnabled) {
            return context.getString(R.string.schedule_summary_disabled)
        }
        val modeLabel = when (state.mode) {
            ScheduleMode.EXACT -> context.getString(R.string.schedule_mode_exact)
            ScheduleMode.INEXACT -> context.getString(R.string.schedule_mode_inexact)
            ScheduleMode.DISABLED -> context.getString(R.string.schedule_mode_unscheduled)
        }
        val next = if (state.hasFutureTrigger) formatDateTime(state.nextTriggerAtMillis) else context.getString(R.string.schedule_pending)
        return context.getString(R.string.template_schedule_next, modeLabel, next)
    }

    fun exactAlarmSummary(context: Context, state: ScheduleState): String {
        return if (state.exactPermissionGranted) {
            context.getString(R.string.exact_alarm_granted)
        } else {
            context.getString(R.string.exact_alarm_fallback)
        }
    }

    fun sampleMeta(context: Context, sample: NtpSample): String {
        return context.getString(
            R.string.template_sample_meta,
            sample.serverLabel,
            formatRtt(sample.roundTripMillis),
            sample.successfulSamples,
            sample.requestedSamples,
        )
    }

    fun logMeta(context: Context, entry: SyncLogEntry): String {
        return context.getString(
            R.string.template_log_meta,
            entry.serverLabel,
            formatOffset(entry.offsetMillis),
            formatRtt(entry.roundTripMillis),
        )
    }

    fun logActionLabel(context: Context, entry: SyncLogEntry): String {
        return when (entry.action) {
            "sample" -> context.getString(R.string.log_action_sample)
            "sync" -> context.getString(R.string.log_action_sync)
            "periodic_sync" -> context.getString(R.string.log_action_periodic_sync)
            "boot_sync" -> context.getString(R.string.log_action_boot_sync)
            "apply_system_ntp" -> context.getString(R.string.log_action_apply_system_ntp)
            "restore_system_ntp" -> context.getString(R.string.log_action_restore_system_ntp)
            "system_refresh" -> context.getString(R.string.log_action_system_refresh)
            else -> entry.action
        }
    }
}
