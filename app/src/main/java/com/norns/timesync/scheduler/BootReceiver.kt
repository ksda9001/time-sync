package com.norns.timesync.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.norns.timesync.data.AppPreferences

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }
        val preferences = AppPreferences(context)
        SyncScheduler(context).onBootCompleted(preferences)
    }
}