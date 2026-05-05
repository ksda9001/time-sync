package com.norns.timesync.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.norns.timesync.R
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.data.SyncLogEntry
import com.norns.timesync.databinding.FragmentTimeSyncBinding
import com.norns.timesync.ntp.NtpSample
import com.norns.timesync.shizuku.ShizukuManager
import com.norns.timesync.sync.TimeSyncRepository
import java.util.Date
import kotlinx.coroutines.launch

class TimeSyncFragment : Fragment() {

    private var _binding: FragmentTimeSyncBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: TimeSyncRepository

    private val intervalOptions = listOf(15, 30, 60, 180, 360, 720)
    private var latestSample: NtpSample? = null
    private var latestMeta: String = "点击刷新采样，读取高精度 NTP 时间。"
    private var busy: Boolean = false

    private val ticker = object : Runnable {
        override fun run() {
            renderLiveClocks()
            binding.root.postDelayed(this, 200L)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentTimeSyncBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = TimeSyncRepository(requireContext())
        setupUi()
        renderStaticState()
        viewLifecycleOwner.lifecycleScope.launch {
            refreshPrivilegeState()
            refreshScheduleState()
            refreshHistory()
            refreshServerSummary()
            if (latestSample == null) {
                try {
                    val measureResult = repository.measureNow(reasonLabel = "进入页面采样")
                    latestSample = measureResult.sample
                    latestMeta = "服务器 ${measureResult.sample.serverLabel} · RTT ${UiFormatters.formatRtt(measureResult.sample.roundTripMillis)} · ${measureResult.sample.successfulSamples}/${measureResult.sample.requestedSamples} 次样本"
                } catch (error: Throwable) {
                    latestMeta = error.message ?: "NTP 采样失败"
                }
                renderLiveClocks()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        binding.root.post(ticker)
        viewLifecycleOwner.lifecycleScope.launch {
            refreshPrivilegeState()
            refreshScheduleState()
            refreshHistory()
            refreshServerSummary()
        }
    }

    override fun onPause() {
        binding.root.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroyView() {
        binding.root.removeCallbacks(ticker)
        _binding = null
        super.onDestroyView()
    }

    private fun setupUi() {
        val labels = intervalOptions.map(::intervalLabel)
        binding.intervalMenu.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, labels))
        binding.intervalMenu.setOnItemClickListener { _, _, position, _ ->
            repository.updateIntervalMinutes(intervalOptions[position])
            viewLifecycleOwner.lifecycleScope.launch { refreshScheduleState() }
        }
        binding.refreshButton.setOnClickListener {
            if (!busy) {
                viewLifecycleOwner.lifecycleScope.launch { refreshSample() }
            }
        }
        binding.syncButton.setOnClickListener {
            if (!busy) {
                viewLifecycleOwner.lifecycleScope.launch { syncNow() }
            }
        }
        binding.exactPermissionButton.setOnClickListener {
            requestExactAlarmPermission()
        }
    }

    private fun renderStaticState() {
        val scheduleState = repository.scheduleState()
        binding.bootSwitch.setOnCheckedChangeListener(null)
        binding.periodicSwitch.setOnCheckedChangeListener(null)
        binding.bootSwitch.isChecked = repository.bootSyncEnabled()
        binding.periodicSwitch.isChecked = repository.scheduledSyncEnabled()
        binding.intervalMenu.setText(intervalLabel(repository.syncIntervalMinutes()), false)
        binding.bootSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.updateBootSyncEnabled(isChecked)
            viewLifecycleOwner.lifecycleScope.launch { refreshScheduleState() }
        }
        binding.periodicSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.updateScheduledSyncEnabled(isChecked)
            viewLifecycleOwner.lifecycleScope.launch { refreshScheduleState() }
        }
        binding.exactPermissionButton.isVisible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        binding.scheduleSummaryValue.text = UiFormatters.scheduleSummary(scheduleState)
        renderLastRun()
        renderHistoryLogs(repository.logs())
        binding.chartView.submitEntries(repository.chartHistory())
        renderLiveClocks()
    }

    private suspend fun refreshSample() {
        setBusy(true, refreshLabel = "采样中...")
        try {
            val result = repository.measureNow()
            latestSample = result.sample
            latestMeta = "服务器 ${result.sample.serverLabel} · RTT ${UiFormatters.formatRtt(result.sample.roundTripMillis)} · ${result.sample.successfulSamples}/${result.sample.requestedSamples} 次样本"
            refreshHistory()
            renderLiveClocks()
            showMessage(result.message)
        } catch (error: Throwable) {
            latestSample = null
            latestMeta = error.message ?: "NTP 采样失败"
            refreshHistory()
            renderLiveClocks()
            showMessage(latestMeta)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun syncNow() {
        setBusy(true, syncLabel = "同步中...")
        try {
            val result = repository.syncNow(reasonLabel = "手动同步", interactivePermission = true)
            latestSample = result.sample
            latestMeta = buildString {
                append(result.message)
                result.sample?.let {
                    append(" · ")
                    append(UiFormatters.formatOffset(it.offsetMillis))
                    append(" · ")
                    append(UiFormatters.formatRtt(it.roundTripMillis))
                }
            }
            refreshPrivilegeState()
            refreshHistory()
            renderLiveClocks()
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun refreshPrivilegeState() {
        val status = ShizukuManager.status()
        binding.statusChip.text = status.label
        binding.statusChip.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink_deep))
        binding.statusChip.backgroundTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(requireContext(), UiFormatters.shizukuChipColor(status)),
        )
        binding.privilegeValue.text = UiFormatters.shizukuDetail(status)
    }

    private suspend fun refreshScheduleState() {
        val state = repository.scheduleState()
        binding.exactStatusValue.text = UiFormatters.exactAlarmSummary(state)
        binding.scheduleSummaryValue.text = UiFormatters.scheduleSummary(state)
        binding.exactPermissionButton.isVisible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !state.exactPermissionGranted
    }

    private suspend fun refreshHistory() {
        binding.chartView.submitEntries(repository.chartHistory())
        renderHistoryLogs(repository.logs())
        renderLastRun()
    }

    private suspend fun refreshServerSummary() {
        binding.serverValue.text = repository.currentServerSpec()
    }

    private fun renderLiveClocks() {
        val systemNow = System.currentTimeMillis()
        binding.systemTimeValue.text = UiFormatters.formatDateTime(systemNow)
        val sample = latestSample
        if (sample == null) {
            binding.ntpTimeValue.text = "--"
            binding.offsetValue.text = "--"
            binding.sampleMetaValue.text = latestMeta
            return
        }
        val elapsedRealtime = SystemClock.elapsedRealtime()
        val ntpNow = sample.currentNtpTimeMillis(elapsedRealtime)
        binding.ntpTimeValue.text = UiFormatters.formatDateTime(ntpNow)
        binding.offsetValue.text = UiFormatters.formatOffset(sample.currentOffsetMillis(elapsedRealtime, systemNow))
        binding.sampleMetaValue.text = latestMeta
    }

    private fun renderLastRun() {
        val lastRun = repository.lastRun()
        binding.lastRunValue.text = buildString {
            append(lastRun.message)
            if (lastRun.timestampMillis > 0L) {
                append("\n")
                append(UiFormatters.formatDateTime(lastRun.timestampMillis))
            }
            if (lastRun.offsetMillis != null || lastRun.roundTripMillis != null) {
                append("\n")
                append(lastRun.serverLabel)
                append(" · ")
                append(UiFormatters.formatOffset(lastRun.offsetMillis))
                append(" · ")
                append(UiFormatters.formatRtt(lastRun.roundTripMillis))
            }
        }
    }

    private fun renderHistoryLogs(entries: List<SyncLogEntry>) {
        binding.logsContainer.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        val subset = entries.take(16)
        if (subset.isEmpty()) {
            binding.logsContainer.addView(inflater.inflate(R.layout.item_log_entry, binding.logsContainer, false).apply {
                findViewById<android.widget.TextView>(R.id.logTitleValue).text = "暂无日志"
                findViewById<android.widget.TextView>(R.id.logTimeValue).text = ""
                findViewById<android.widget.TextView>(R.id.logMessageValue).text = "执行采样、同步或系统 NTP 操作后会在这里留下记录。"
                findViewById<android.widget.TextView>(R.id.logMetaValue).text = ""
            })
            return
        }
        subset.forEach { entry ->
            val itemView = inflater.inflate(R.layout.item_log_entry, binding.logsContainer, false)
            itemView.findViewById<android.widget.TextView>(R.id.logTitleValue).text = UiFormatters.logActionLabel(entry)
            itemView.findViewById<android.widget.TextView>(R.id.logTimeValue).text = UiFormatters.formatShortTime(entry.timestampMillis)
            itemView.findViewById<android.widget.TextView>(R.id.logMessageValue).text = entry.message
            itemView.findViewById<android.widget.TextView>(R.id.logMetaValue).text = "${entry.serverLabel} · ${UiFormatters.formatOffset(entry.offsetMillis)} · ${UiFormatters.formatRtt(entry.roundTripMillis)}"
            binding.logsContainer.addView(itemView)
        }
    }

    private fun setBusy(busy: Boolean, refreshLabel: String = "刷新采样", syncLabel: String = "同步 NTP 时间") {
        this.busy = busy
        binding.refreshButton.isEnabled = !busy
        binding.syncButton.isEnabled = !busy
        binding.exactPermissionButton.isEnabled = !busy
        binding.refreshButton.text = if (busy) refreshLabel else "刷新采样"
        binding.syncButton.text = if (busy) syncLabel else "同步 NTP 时间"
    }

    private fun intervalLabel(minutes: Int): String {
        return when {
            minutes < 60 -> "$minutes 分钟"
            minutes % 60 == 0 -> "${minutes / 60} 小时"
            else -> "$minutes 分钟"
        }
    }

    private fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${requireContext().packageName}")
        }
        startActivity(intent)
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
    }
}