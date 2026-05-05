package com.norns.timesync.data

data class ScheduleState(
    val periodicEnabled: Boolean,
    val bootSyncEnabled: Boolean,
    val mode: ScheduleMode,
    val nextTriggerAtMillis: Long,
    val exactPermissionGranted: Boolean,
) {
    val hasFutureTrigger: Boolean
        get() = nextTriggerAtMillis > 0L
}

enum class ScheduleMode {
    DISABLED,
    EXACT,
    INEXACT,
}