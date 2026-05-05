package com.norns.timesync.data

import org.json.JSONObject

data class SyncLogEntry(
    val timestampMillis: Long,
    val action: String,
    val success: Boolean,
    val reason: String,
    val serverLabel: String,
    val offsetMillis: Double?,
    val roundTripMillis: Double?,
    val message: String,
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("timestampMillis", timestampMillis)
            put("action", action)
            put("success", success)
            put("reason", reason)
            put("serverLabel", serverLabel)
            put("offsetMillis", offsetMillis)
            put("roundTripMillis", roundTripMillis)
            put("message", message)
        }
    }

    companion object {
        fun fromJson(jsonObject: JSONObject): SyncLogEntry {
            return SyncLogEntry(
                timestampMillis = jsonObject.optLong("timestampMillis"),
                action = jsonObject.optString("action"),
                success = jsonObject.optBoolean("success"),
                reason = jsonObject.optString("reason"),
                serverLabel = jsonObject.optString("serverLabel"),
                offsetMillis = jsonObject.optDoubleOrNull("offsetMillis"),
                roundTripMillis = jsonObject.optDoubleOrNull("roundTripMillis"),
                message = jsonObject.optString("message"),
            )
        }
    }
}

private fun JSONObject.optDoubleOrNull(key: String): Double? {
    return if (isNull(key)) null else optDouble(key)
}