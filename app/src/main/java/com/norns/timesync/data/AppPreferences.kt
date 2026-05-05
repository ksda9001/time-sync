package com.norns.timesync.data

import android.content.Context
import androidx.core.content.edit
import com.norns.timesync.R
import org.json.JSONArray

class AppPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var serverSpec: String
        get() = preferences.getString(KEY_SERVER_SPEC, DEFAULT_SERVER_SPEC) ?: DEFAULT_SERVER_SPEC
        set(value) = preferences.edit { putString(KEY_SERVER_SPEC, value.ifBlank { DEFAULT_SERVER_SPEC }) }

    var bootSyncEnabled: Boolean
        get() = preferences.getBoolean(KEY_BOOT_SYNC_ENABLED, false)
        set(value) = preferences.edit { putBoolean(KEY_BOOT_SYNC_ENABLED, value) }

    var scheduledSyncEnabled: Boolean
        get() = preferences.getBoolean(KEY_SCHEDULED_SYNC_ENABLED, false)
        set(value) = preferences.edit { putBoolean(KEY_SCHEDULED_SYNC_ENABLED, value) }

    var syncIntervalMinutes: Int
        get() = preferences.getInt(KEY_SYNC_INTERVAL_MINUTES, DEFAULT_SYNC_INTERVAL_MINUTES)
        set(value) = preferences.edit { putInt(KEY_SYNC_INTERVAL_MINUTES, value.coerceAtLeast(MIN_SYNC_INTERVAL_MINUTES)) }

    var cachedSystemNtpOverride: String
        get() = preferences.getString(KEY_SYSTEM_NTP_OVERRIDE, "") ?: ""
        set(value) = preferences.edit { putString(KEY_SYSTEM_NTP_OVERRIDE, value) }

    var cachedSystemNtpStateJson: String
        get() = preferences.getString(KEY_SYSTEM_NTP_STATE_JSON, "") ?: ""
        set(value) = preferences.edit { putString(KEY_SYSTEM_NTP_STATE_JSON, value) }

    var nextScheduledAtMillis: Long
        get() = preferences.getLong(KEY_NEXT_SCHEDULED_AT_MILLIS, 0L)
        set(value) = preferences.edit { putLong(KEY_NEXT_SCHEDULED_AT_MILLIS, value) }

    var currentScheduleMode: ScheduleMode
        get() = runCatching { ScheduleMode.valueOf(preferences.getString(KEY_SCHEDULE_MODE, ScheduleMode.DISABLED.name) ?: ScheduleMode.DISABLED.name) }
            .getOrDefault(ScheduleMode.DISABLED)
        set(value) = preferences.edit { putString(KEY_SCHEDULE_MODE, value.name) }

    fun saveLastRun(message: String, timestampMillis: Long, offsetMillis: Double?, roundTripMillis: Double?, serverLabel: String) {
        preferences.edit {
            putString(KEY_LAST_RUN_MESSAGE, message)
            putLong(KEY_LAST_RUN_TIMESTAMP, timestampMillis)
            if (offsetMillis == null) {
                remove(KEY_LAST_RUN_OFFSET)
            } else {
                putString(KEY_LAST_RUN_OFFSET, offsetMillis.toString())
            }
            if (roundTripMillis == null) {
                remove(KEY_LAST_RUN_RTT)
            } else {
                putString(KEY_LAST_RUN_RTT, roundTripMillis.toString())
            }
            putString(KEY_LAST_RUN_SERVER, serverLabel)
        }
    }

    fun readLastRun(): LastRun {
        val waiting = appContext.getString(R.string.last_run_waiting)
        return LastRun(
            message = preferences.getString(KEY_LAST_RUN_MESSAGE, waiting) ?: waiting,
            timestampMillis = preferences.getLong(KEY_LAST_RUN_TIMESTAMP, 0L),
            offsetMillis = preferences.getString(KEY_LAST_RUN_OFFSET, null)?.toDoubleOrNull(),
            roundTripMillis = preferences.getString(KEY_LAST_RUN_RTT, null)?.toDoubleOrNull(),
            serverLabel = preferences.getString(KEY_LAST_RUN_SERVER, serverSpec) ?: serverSpec,
        )
    }

    fun appendLog(entry: SyncLogEntry) {
        val existing = readLogs(MAX_LOG_ENTRIES).toMutableList()
        existing += entry
        val normalized = existing
            .sortedByDescending { it.timestampMillis }
            .take(MAX_LOG_ENTRIES)
        preferences.edit {
            putString(
                KEY_SYNC_LOGS_JSON,
                JSONArray(normalized.map { it.toJson() }).toString(),
            )
        }
    }

    fun readLogs(limit: Int = MAX_LOG_ENTRIES): List<SyncLogEntry> {
        val raw = preferences.getString(KEY_SYNC_LOGS_JSON, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    add(SyncLogEntry.fromJson(array.getJSONObject(index)))
                }
            }
        }.getOrDefault(emptyList()).sortedByDescending { it.timestampMillis }.take(limit)
    }

    fun readChartHistory(limit: Int = DEFAULT_CHART_ENTRIES): List<SyncLogEntry> {
        return readLogs(MAX_LOG_ENTRIES)
            .filter { it.offsetMillis != null }
            .sortedBy { it.timestampMillis }
            .takeLast(limit)
    }

    data class LastRun(
        val message: String,
        val timestampMillis: Long,
        val offsetMillis: Double?,
        val roundTripMillis: Double?,
        val serverLabel: String,
    )

    companion object {
        const val DEFAULT_SERVER_SPEC = "time.cloudflare.com"
        const val DEFAULT_SYNC_INTERVAL_MINUTES = 60
        const val MIN_SYNC_INTERVAL_MINUTES = 15
        const val MAX_LOG_ENTRIES = 120
        const val DEFAULT_CHART_ENTRIES = 32

        private const val PREFS_NAME = "time_sync_preferences"
        private const val KEY_SERVER_SPEC = "server_spec"
        private const val KEY_BOOT_SYNC_ENABLED = "boot_sync_enabled"
        private const val KEY_SCHEDULED_SYNC_ENABLED = "scheduled_sync_enabled"
        private const val KEY_SYNC_INTERVAL_MINUTES = "sync_interval_minutes"
        private const val KEY_SYSTEM_NTP_OVERRIDE = "system_ntp_override"
        private const val KEY_SYSTEM_NTP_STATE_JSON = "system_ntp_state_json"
        private const val KEY_NEXT_SCHEDULED_AT_MILLIS = "next_scheduled_at_millis"
        private const val KEY_SCHEDULE_MODE = "schedule_mode"
        private const val KEY_SYNC_LOGS_JSON = "sync_logs_json"
        private const val KEY_LAST_RUN_MESSAGE = "last_run_message"
        private const val KEY_LAST_RUN_TIMESTAMP = "last_run_timestamp"
        private const val KEY_LAST_RUN_OFFSET = "last_run_offset"
        private const val KEY_LAST_RUN_RTT = "last_run_rtt"
        private const val KEY_LAST_RUN_SERVER = "last_run_server"
    }
}
