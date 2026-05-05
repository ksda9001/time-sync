package com.norns.timesync.shizuku

interface PrivilegedTimeBackend {
    suspend fun setSystemTime(referenceTimeMillis: Long, referenceElapsedRealtimeMillis: Long): Boolean
    suspend fun setNtpServer(serverSpec: String): Boolean
    suspend fun restoreNtpServer(): Boolean
    suspend fun getCurrentNtpServerOverride(): String
    suspend fun refreshNetworkTime(): Boolean
    suspend fun getGlobalSetting(key: String): String
    suspend fun dumpNetworkTimeService(): String
}