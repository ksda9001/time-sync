package com.norns.timesync.ntp

data class NtpSample(
    val serverLabel: String,
    val referenceTimeMillis: Long,
    val referenceElapsedRealtimeMillis: Long,
    val offsetMillis: Double,
    val roundTripMillis: Double,
    val successfulSamples: Int,
    val requestedSamples: Int,
) {
    fun currentNtpTimeMillis(nowElapsedRealtimeMillis: Long): Long {
        return referenceTimeMillis + (nowElapsedRealtimeMillis - referenceElapsedRealtimeMillis)
    }

    fun currentOffsetMillis(nowElapsedRealtimeMillis: Long, systemTimeMillis: Long): Double {
        return currentNtpTimeMillis(nowElapsedRealtimeMillis) - systemTimeMillis.toDouble()
    }
}
