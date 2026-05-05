package com.norns.timesync.data

import android.content.Context
import com.norns.timesync.R
import com.norns.timesync.ntp.NtpServerSpecParser
import java.time.Duration
import org.json.JSONArray
import org.json.JSONObject

data class SystemNtpState(
    val available: Boolean,
    val activeSource: String,
    val overrideSpec: String,
    val overrideValid: Boolean,
    val activeServerUris: List<String>,
    val timeoutMillis: Long?,
    val autoTimeEnabled: Boolean?,
    val lastSuccessfulServerUri: String?,
    val cachedTimeResult: String?,
    val cacheAgeDescription: String?,
    val summary: String,
    val rawDump: String,
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("available", available)
            put("activeSource", activeSource)
            put("overrideSpec", overrideSpec)
            put("overrideValid", overrideValid)
            put("activeServerUris", JSONArray(activeServerUris))
            put("timeoutMillis", timeoutMillis)
            put("autoTimeEnabled", autoTimeEnabled)
            put("lastSuccessfulServerUri", lastSuccessfulServerUri)
            put("cachedTimeResult", cachedTimeResult)
            put("cacheAgeDescription", cacheAgeDescription)
            put("summary", summary)
            put("rawDump", rawDump)
        }.toString()
    }

    companion object {
        fun unavailable(context: Context, message: String): SystemNtpState {
            return SystemNtpState(
                available = false,
                activeSource = context.getString(R.string.source_unavailable),
                overrideSpec = "",
                overrideValid = false,
                activeServerUris = emptyList(),
                timeoutMillis = null,
                autoTimeEnabled = null,
                lastSuccessfulServerUri = null,
                cachedTimeResult = null,
                cacheAgeDescription = null,
                summary = message,
                rawDump = "",
            )
        }

        fun fromCached(json: String?): SystemNtpState? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(json)
                val servers = root.optJSONArray("activeServerUris")?.let { array ->
                    buildList {
                        for (index in 0 until array.length()) {
                            add(array.optString(index))
                        }
                    }
                }.orEmpty()
                SystemNtpState(
                    available = root.optBoolean("available"),
                    activeSource = root.optString("activeSource"),
                    overrideSpec = root.optString("overrideSpec"),
                    overrideValid = root.optBoolean("overrideValid"),
                    activeServerUris = servers,
                    timeoutMillis = root.optLongOrNull("timeoutMillis"),
                    autoTimeEnabled = root.optBooleanOrNull("autoTimeEnabled"),
                    lastSuccessfulServerUri = root.optStringOrNull("lastSuccessfulServerUri"),
                    cachedTimeResult = root.optStringOrNull("cachedTimeResult"),
                    cacheAgeDescription = root.optStringOrNull("cacheAgeDescription"),
                    summary = root.optString("summary"),
                    rawDump = root.optString("rawDump"),
                )
            }.getOrNull()
        }

        fun fromPrivilegedSnapshot(
            context: Context,
            overrideSpec: String,
            timeoutRaw: String,
            autoTimeRaw: String,
            dump: String,
        ): SystemNtpState {
            val overrideValid = NtpServerSpecParser.parseOrNull(overrideSpec) != null
            val activeServerUris = parseServerUris(dump).ifEmpty {
                NtpServerSpecParser.parseOrNull(overrideSpec)?.map { it.toString() }.orEmpty()
            }
            val timeoutMillis = timeoutRaw.trim().toLongOrNull() ?: parseTimeoutFromDump(dump)
            val autoTimeEnabled = when (autoTimeRaw.trim()) {
                "1" -> true
                "0" -> false
                else -> null
            }
            val lastSuccessful = dump.lineValue("mLastSuccessfulNtpServerUri=")
            val cachedTime = dump.lineValue("mTimeResult=")
            val cacheAge = dump.lineValue("mTimeResult.getAgeMillis()=")
            val activeSource = when {
                overrideSpec.isBlank() -> context.getString(R.string.source_rom_default)
                overrideValid -> context.getString(R.string.source_global_override)
                else -> context.getString(R.string.source_invalid_override)
            }
            val summary = buildList {
                add(context.getString(R.string.template_state_source, activeSource))
                if (activeServerUris.isNotEmpty()) {
                    add(context.getString(R.string.template_state_active_servers, activeServerUris.joinToString()))
                }
                if (timeoutMillis != null) {
                    add(context.getString(R.string.template_state_timeout, timeoutMillis))
                }
                if (autoTimeEnabled != null) {
                    add(
                        if (autoTimeEnabled) {
                            context.getString(R.string.template_state_auto_time_on)
                        } else {
                            context.getString(R.string.template_state_auto_time_off)
                        },
                    )
                }
                if (!lastSuccessful.isNullOrBlank()) {
                    add(context.getString(R.string.template_state_last_successful, lastSuccessful))
                }
                if (!cacheAge.isNullOrBlank()) {
                    add(context.getString(R.string.template_state_cache_age, cacheAge))
                }
            }.joinToString("\n")
            return SystemNtpState(
                available = true,
                activeSource = activeSource,
                overrideSpec = overrideSpec,
                overrideValid = overrideValid,
                activeServerUris = activeServerUris,
                timeoutMillis = timeoutMillis,
                autoTimeEnabled = autoTimeEnabled,
                lastSuccessfulServerUri = lastSuccessful,
                cachedTimeResult = cachedTime,
                cacheAgeDescription = cacheAge,
                summary = summary.ifBlank { context.getString(R.string.message_state_summary_empty) },
                rawDump = dump,
            )
        }

        private fun parseServerUris(dump: String): List<String> {
            val regex = Regex("ntp://[^,\\] )]+")
            return regex.findAll(dump).map { it.value }.distinct().toList()
        }

        private fun parseTimeoutFromDump(dump: String): Long? {
            val match = Regex("PT[0-9.]+S").find(dump)?.value ?: return null
            return runCatching { Duration.parse(match).toMillis() }.getOrNull()
        }
    }
}

private fun String.lineValue(prefix: String): String? {
    return lineSequence().firstOrNull { it.trim().startsWith(prefix) }?.substringAfter(prefix)?.trim()?.takeIf { it.isNotBlank() }
}

private fun JSONObject.optBooleanOrNull(key: String): Boolean? {
    return if (isNull(key)) null else optBoolean(key)
}

private fun JSONObject.optLongOrNull(key: String): Long? {
    return if (isNull(key)) null else optLong(key)
}

private fun JSONObject.optStringOrNull(key: String): String? {
    return optString(key).takeIf { it.isNotBlank() }
}
