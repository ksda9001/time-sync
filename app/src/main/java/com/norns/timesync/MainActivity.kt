package com.norns.timesync

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.tabs.TabLayout
import com.norns.timesync.databinding.ActivityMainBinding
import com.norns.timesync.ui.NtpSettingsFragment
import com.norns.timesync.ui.TimeSyncFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        setupTabs(savedInstanceState?.getInt(KEY_SELECTED_TAB) ?: TAB_TIME_SYNC)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED_TAB, binding.tabLayout.selectedTabPosition.coerceAtLeast(0))
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContent) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(
                left = view.paddingLeft,
                top = systemBars.top + dp(12),
                right = view.paddingRight,
                bottom = systemBars.bottom + dp(12),
            )
            insets
        }
    }

    private fun setupTabs(selectedTab: Int) {
        binding.tabLayout.removeAllTabs()
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText("时间同步"), false)
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText("NTP 设置"), false)
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                showTab(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit

            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.tabLayout.getTabAt(selectedTab)?.select() ?: binding.tabLayout.getTabAt(TAB_TIME_SYNC)?.select()
    }

    private fun showTab(position: Int) {
        val fragment = when (position) {
            TAB_NTP_SETTINGS -> NtpSettingsFragment()
            else -> TimeSyncFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(binding.fragmentContainer.id, fragment)
            .commit()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab"
        private const val TAB_TIME_SYNC = 0
        private const val TAB_NTP_SETTINGS = 1
    }
}