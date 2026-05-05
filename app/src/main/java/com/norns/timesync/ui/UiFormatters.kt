package com.norns.timesync.ui

import com.norns.timesync.R
import com.norns.timesync.data.ScheduleMode
import com.norns.timesync.data.ScheduleState
import com.norns.timesync.data.SyncLogEntry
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

    fun shizukuDetail(status: ShizukuManager.Status): String {
        return when {
            !status.binderAlive -> "未检测到运行中的 Shizuku / Sui。系统时间同步、系统 NTP 覆写和系统状态读取当前不可用。"
            !status.permissionGranted -> "Shizuku 已运行，但当前 App 还没有 shell 权限。首次执行同步或系统写入时会请求授权。"
            status.backendUid == 0 -> "当前由 Root 后端执行特权操作，开机同步会更稳定。"
            status.backendUid == 2_000 -> "当前由 ADB shell 后端执行特权操作。重启后通常需要重新启动 Shizuku。"
            else -> "当前后端 UID: ${status.backendUid ?: "unknown"}"
        }
    }

    fun shizukuChipColor(status: ShizukuManager.Status): Int {
        return when {
            !status.binderAlive -> R.color.glass_warning
            !status.permissionGranted -> R.color.glass_sun
            else -> R.color.glass_cyan
        }
    }

    fun scheduleSummary(state: ScheduleState): String {
        if (!state.periodicEnabled) {
            return "定时同步已关闭。"
        }
        val modeLabel = when (state.mode) {
            ScheduleMode.EXACT -> "精确闹钟"
            ScheduleMode.INEXACT -> "空闲态容许闹钟"
            ScheduleMode.DISABLED -> "未调度"
        }
        val next = if (state.hasFutureTrigger) formatDateTime(state.nextTriggerAtMillis) else "待调度"
        return "$modeLabel · 下次计划 $next"
    }

    fun exactAlarmSummary(state: ScheduleState): String {
        return if (state.exactPermissionGranted) {
            "精确定时已可用"
        } else {
            "未获精确定时权限，当前会回退到近似闹钟"
        }
    }

    fun logActionLabel(entry: SyncLogEntry): String {
        return when (entry.action) {
            "sample" -> "采样"
            "sync" -> "手动同步"
            "periodic_sync" -> "定时同步"
            "boot_sync" -> "开机同步"
            "apply_system_ntp" -> "写入系统 NTP"
            "restore_system_ntp" -> "还原系统 NTP"
            "system_refresh" -> "刷新系统网络时间"
            else -> entry.action
        }
    }
}