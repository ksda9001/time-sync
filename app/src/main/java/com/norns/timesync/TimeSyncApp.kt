package com.norns.timesync

import android.app.Application
import com.google.android.material.color.DynamicColors

class TimeSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
