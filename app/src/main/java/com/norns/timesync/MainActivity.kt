package com.norns.timesync

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.viewpager2.widget.ViewPager2
import com.norns.timesync.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            renderDockSelection(position)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        setupPager(savedInstanceState?.getInt(KEY_SELECTED_TAB) ?: TAB_TIME_SYNC)
        setupDock()
        binding.dockBar.doOnLayout {
            renderDockSelection(binding.viewPager.currentItem, animate = false)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED_TAB, binding.viewPager.currentItem)
    }

    override fun onDestroy() {
        binding.viewPager.unregisterOnPageChangeCallback(pageChangeCallback)
        super.onDestroy()
    }

    private fun setupInsets() {
        val baseDockBottomMargin = (binding.tabDock.layoutParams as CoordinatorLayout.LayoutParams).bottomMargin
        val basePagerBottomPadding = binding.viewPager.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.root.updatePadding(
                left = binding.root.paddingLeft,
                top = systemBars.top,
                right = binding.root.paddingRight,
                bottom = 0,
            )
            binding.viewPager.updatePadding(bottom = basePagerBottomPadding + systemBars.bottom)
            binding.tabDock.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                bottomMargin = baseDockBottomMargin + systemBars.bottom
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupPager(selectedTab: Int) {
        binding.viewPager.adapter = MainTabsAdapter(this)
        binding.viewPager.offscreenPageLimit = 2
        binding.viewPager.registerOnPageChangeCallback(pageChangeCallback)
        binding.viewPager.setCurrentItem(selectedTab.coerceIn(TAB_TIME_SYNC, TAB_NTP_SETTINGS), false)
    }

    private fun setupDock() {
        binding.tabSync.setOnClickListener { selectTab(TAB_TIME_SYNC) }
        binding.tabNtp.setOnClickListener { selectTab(TAB_NTP_SETTINGS) }
    }

    private fun selectTab(position: Int) {
        if (binding.viewPager.currentItem != position) {
            binding.viewPager.setCurrentItem(position, true)
        } else {
            renderDockSelection(position)
        }
    }

    private fun renderDockSelection(position: Int, animate: Boolean = true) {
        setDockItemSelected(
            container = binding.tabSync,
            badge = binding.syncBadge,
            label = binding.syncLabel,
            selected = position == TAB_TIME_SYNC,
            animate = animate,
        )
        setDockItemSelected(
            container = binding.tabNtp,
            badge = binding.ntpBadge,
            label = binding.ntpLabel,
            selected = position == TAB_NTP_SETTINGS,
            animate = animate,
        )
    }

    private fun setDockItemSelected(
        container: View,
        badge: View,
        label: TextView,
        selected: Boolean,
        animate: Boolean,
    ) {
        container.isSelected = selected
        badge.isSelected = selected
        label.isSelected = selected
        val elevation = 0f
        val translationY = 0f
        val alpha = if (selected) 1f else 0.72f
        if (animate) {
            container.animate()
                .translationY(translationY)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(alpha)
                .setDuration(180L)
                .start()
        } else {
            container.translationY = translationY
            container.scaleX = 1f
            container.scaleY = 1f
            container.alpha = alpha
        }
        container.elevation = elevation
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab"
        private const val TAB_TIME_SYNC = 0
        private const val TAB_NTP_SETTINGS = 1
    }
}
