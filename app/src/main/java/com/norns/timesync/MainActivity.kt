package com.norns.timesync

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayoutMediator
import com.norns.timesync.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        setupPager(savedInstanceState?.getInt(KEY_SELECTED_TAB) ?: TAB_TIME_SYNC)
        setupTabs()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED_TAB, binding.viewPager.currentItem)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.rootContent.updatePadding(
                left = binding.rootContent.paddingLeft,
                top = systemBars.top + dp(8),
                right = binding.rootContent.paddingRight,
                bottom = systemBars.bottom + dp(132),
            )
            binding.tabDock.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                bottomMargin = systemBars.bottom + dp(18)
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupPager(selectedTab: Int) {
        binding.viewPager.adapter = MainTabsAdapter(this)
        binding.viewPager.offscreenPageLimit = 2
        binding.viewPager.setCurrentItem(selectedTab.coerceIn(TAB_TIME_SYNC, TAB_NTP_SETTINGS), false)
        binding.viewPager.setPageTransformer(FadeThroughPageTransformer())
    }

    private fun setupTabs() {
        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            tab.text = getString(
                when (position) {
                    TAB_NTP_SETTINGS -> R.string.tab_ntp_settings
                    else -> R.string.tab_time_sync
                }
            )
        }.attach()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class FadeThroughPageTransformer : ViewPager2.PageTransformer {
        override fun transformPage(page: android.view.View, position: Float) {
            page.alpha = when {
                position <= -1f || position >= 1f -> 0.72f
                position < 0f -> 0.72f + (position + 1f) * 0.28f
                else -> 1f - position * 0.28f
            }
            val offset = page.width * 0.06f
            page.translationX = -position * offset
            val scale = 0.96f + (1f - kotlin.math.abs(position)) * 0.04f
            page.scaleX = scale
            page.scaleY = scale
        }
    }

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab"
        private const val TAB_TIME_SYNC = 0
        private const val TAB_NTP_SETTINGS = 1
    }
}
