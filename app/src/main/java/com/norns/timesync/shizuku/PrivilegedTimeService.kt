package com.norns.timesync.shizuku

import android.content.Context
import android.os.SystemClock
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class PrivilegedTimeService() : IPrivilegedTimeService.Stub() {

    @Keep
    constructor(context: Context) : this()

    override fun setSystemTime(referenceTimeMillis: Long, referenceElapsedRealtimeMillis: Long): Boolean {
        val targetTimeMillis = referenceTimeMillis + (SystemClock.elapsedRealtime() - referenceElapsedRealtimeMillis)
        val primary = runCommand("/system/bin/date", "-u", "-s", buildEpochDate(targetTimeMillis))
        if (primary.exitCode == 0) {
            return true
        }
        val legacy = buildLegacyDate(targetTimeMillis)
        val fallback = runCommand("/system/bin/date", legacy)
        if (fallback.exitCode == 0) {
            return true
        }
        return runCommand("/system/bin/date", "-s", legacy).exitCode == 0
    }

    override fun setNtpServer(serverSpec: String): Boolean {
        if (serverSpec.isBlank()) {
            return false
        }
        return runCommand("/system/bin/settings", "put", "global", "ntp_server", serverSpec).exitCode == 0
    }

    override fun restoreNtpServer(): Boolean {
        return runCommand("/system/bin/settings", "delete", "global", "ntp_server").exitCode == 0
    }

    override fun getCurrentNtpServerOverride(): String {
        val value = getGlobalSetting("ntp_server").trim()
        return if (value == "null") "" else value
    }

    override fun refreshNetworkTime(): Boolean {
        val result = runCommand("/system/bin/cmd", "network_time_update_service", "force_refresh")
        return result.exitCode == 0
    }

    override fun getGlobalSetting(key: String): String {
        val result = runCommand("/system/bin/settings", "get", "global", key)
        if (result.exitCode != 0) {
            return ""
        }
        return result.output.trim().takeIf { it != "null" } ?: ""
    }

    override fun dumpNetworkTimeService(): String {
        val dumpResult = runCommand("/system/bin/cmd", "network_time_update_service", "dump")
        if (dumpResult.exitCode == 0 && dumpResult.output.isNotBlank()) {
            return dumpResult.output.trim()
        }
        val fallback = runCommand("/system/bin/dumpsys", "network_time_update_service")
        return if (fallback.exitCode == 0) fallback.output.trim() else ""
    }

    private fun buildEpochDate(targetTimeMillis: Long): String {
        val seconds = targetTimeMillis / 1_000L
        val millis = abs(targetTimeMillis % 1_000L)
        return "@$seconds.${millis.toString().padStart(3, '0')}"
    }

    private fun buildLegacyDate(targetTimeMillis: Long): String {
        val formatter = SimpleDateFormat("MMddHHmmyyyy.ss", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return formatter.format(Date(targetTimeMillis))
    }

    private fun runCommand(vararg command: String): CommandResult {
        return try {
            val process = ProcessBuilder(command.toList())
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readText()
            }
            val exitCode = process.waitFor()
            CommandResult(exitCode, output)
        } catch (error: Throwable) {
            CommandResult(-1, error.message ?: "unknown error")
        }
    }

    private data class CommandResult(
        val exitCode: Int,
        val output: String,
    )
}