package com.norns.timesync.data

import androidx.annotation.StringRes
import com.norns.timesync.R

data class NtpPreset(
    val id: String,
    @param:StringRes val nameRes: Int,
    val serverSpec: String,
    @param:StringRes val noteRes: Int,
    @param:StringRes val cautionRes: Int? = null,
)

object NtpPresets {
    val defaults: List<NtpPreset> = listOf(
        NtpPreset(
            id = "cloudflare",
            nameRes = R.string.preset_cloudflare_name,
            serverSpec = "time.cloudflare.com",
            noteRes = R.string.preset_cloudflare_note,
        ),
        NtpPreset(
            id = "google",
            nameRes = R.string.preset_google_name,
            serverSpec = "time.google.com",
            noteRes = R.string.preset_google_note,
            cautionRes = R.string.preset_google_caution,
        ),
        NtpPreset(
            id = "nist",
            nameRes = R.string.preset_nist_name,
            serverSpec = "time.nist.gov",
            noteRes = R.string.preset_nist_note,
        ),
    )

    fun findById(id: String?): NtpPreset? {
        return defaults.firstOrNull { it.id == id }
    }
}
