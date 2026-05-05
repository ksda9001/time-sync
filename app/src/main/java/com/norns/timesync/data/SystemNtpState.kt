package com.norns.timesync.data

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
        fun unavailable(message: String): SystemNtpState {
            return SystemNtpState(
                available = false,
                activeSource = "不可用",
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
                overrideSpec.isBlank() -> "ROM 默认 config_ntpServers"
                overrideValid -> "Settings.Global.NTP_SERVER 覆写"
                else -> "覆写值无效，当前回退到 ROM 默认配置"
            }
            val summary = buildList {
                add("来源: $activeSource")
                if (activeServerUris.isNotEmpty()) {
                    add("活动服务器: ${activeServerUris.joinToString()}")
                }
                if (timeoutMillis != null) {
                    add("超时: ${timeoutMillis} ms")
                }
                if (autoTimeEnabled != null) {
                    add(if (autoTimeEnabled) "系统自动时间: 已开启" else "系统自动时间: 已关闭")
                }
                if (!lastSuccessful.isNullOrBlank()) {
                    add("最近成功服务器: $lastSuccessful")
                }
                if (!cacheAge.isNullOrBlank()) {
                    add("缓存年龄: $cacheAge")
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
                summary = summary.ifBlank { "已读取系统 NTP 状态，但没有更多诊断信息。" },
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