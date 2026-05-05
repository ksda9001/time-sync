package com.norns.timesync

import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.norns.timesync.ui.NtpSettingsFragment
import com.norns.timesync.ui.TimeSyncFragment

class MainTabsAdapter(activity: AppCompatActivity) : FragmentStateAdapter(activity) {

    override fun getItemCount(): Int = 2

    override fun createFragment(position: Int): Fragment {
        return when (position) {
            1 -> NtpSettingsFragment()
            else -> TimeSyncFragment()
        }
    }
}
