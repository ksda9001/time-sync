package com.norns.timesync.data

data class NtpPreset(
    val id: String,
    val name: String,
    val serverSpec: String,
    val note: String,
    val caution: String? = null,
)

object NtpPresets {
    val defaults: List<NtpPreset> = listOf(
        NtpPreset(
            id = "cloudflare",
            name = "Cloudflare Time",
            serverSpec = "time.cloudflare.com",
            note = "Cloudflare 官方免费公共 NTP，走全球 Anycast。",
        ),
        NtpPreset(
            id = "google",
            name = "Google Public NTP",
            serverSpec = "time.google.com",
            note = "Google 官方免费公共 NTP，可商用，无 SLA。",
            caution = "Google 使用 leap smear，不建议与非 smear 源混用。",
        ),
        NtpPreset(
            id = "nist",
            name = "NIST Official Time",
            serverSpec = "time.nist.gov",
            note = "NIST 官方互联网授时服务，免费提供可追溯时间。",
        ),
    )

    fun findById(id: String?): NtpPreset? {
        return defaults.firstOrNull { it.id == id }
    }
}