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
import com.norns.timesync.data.SyncLogEntry
import com.norns.timesync.databinding.FragmentTimeSyncBinding
import com.norns.timesync.ntp.NtpSample
import com.norns.timesync.shizuku.ShizukuManager
import com.norns.timesync.sync.TimeSyncRepository
import kotlinx.coroutines.launch

class TimeSyncFragment : Fragment() {

    private var _binding: FragmentTimeSyncBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: TimeSyncRepository

    private val intervalOptions = listOf(15, 30, 60, 180, 360, 720)
    private var latestSample: NtpSample? = null
    private var latestMeta: String = ""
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
        latestMeta = getString(R.string.message_tap_refresh_to_sample)
        setupUi()
        renderStaticState()
        viewLifecycleOwner.lifecycleScope.launch {
            refreshPrivilegeState()
            refreshScheduleState()
            refreshHistory()
            refreshServerSummary()
            if (latestSample == null) {
                try {
                    val measureResult = repository.measureNow(getString(R.string.reason_enter_page_sample))
                    latestSample = measureResult.sample
                    latestMeta = UiFormatters.sampleMeta(requireContext(), measureResult.sample)
                } catch (error: Throwable) {
                    latestMeta = error.message ?: getString(R.string.error_ntp_measure_failed)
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
        val labels = intervalOptions.map { UiFormatters.intervalLabel(requireContext(), it) }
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
        binding.intervalMenu.setText(UiFormatters.intervalLabel(requireContext(), repository.syncIntervalMinutes()), false)
        binding.bootSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.updateBootSyncEnabled(isChecked)
            viewLifecycleOwner.lifecycleScope.launch { refreshScheduleState() }
        }
        binding.periodicSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.updateScheduledSyncEnabled(isChecked)
            viewLifecycleOwner.lifecycleScope.launch { refreshScheduleState() }
        }
        binding.exactPermissionButton.isVisible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        binding.scheduleSummaryValue.text = UiFormatters.scheduleSummary(requireContext(), scheduleState)
        renderLastRun()
        renderHistoryLogs(repository.logs())
        binding.chartView.submitEntries(repository.chartHistory())
        renderLiveClocks()
    }

    private suspend fun refreshSample() {
        setBusy(true, refreshLabel = getString(R.string.button_sampling))
        try {
            val result = repository.measureNow(getString(R.string.reason_manual_sample))
            latestSample = result.sample
            latestMeta = UiFormatters.sampleMeta(requireContext(), result.sample)
            refreshHistory()
            renderLiveClocks()
            showMessage(result.message)
        } catch (error: Throwable) {
            latestSample = null
            latestMeta = error.message ?: getString(R.string.error_ntp_measure_failed)
            refreshHistory()
            renderLiveClocks()
            showMessage(latestMeta)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun syncNow() {
        setBusy(true, syncLabel = getString(R.string.button_syncing))
        try {
            val result = repository.syncNow(reasonLabel = getString(R.string.reason_manual_sync), interactivePermission = true)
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
        binding.statusChip.text = UiFormatters.shizukuStatusLabel(requireContext(), status)
        binding.statusChip.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink_deep))
        binding.statusChip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(requireContext(), UiFormatters.shizukuChipColor(status)),
        )
        binding.privilegeValue.text = UiFormatters.shizukuDetail(requireContext(), status)
    }

    private suspend fun refreshScheduleState() {
        val state = repository.scheduleState()
        binding.exactStatusValue.text = UiFormatters.exactAlarmSummary(requireContext(), state)
        binding.scheduleSummaryValue.text = UiFormatters.scheduleSummary(requireContext(), state)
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
        val placeholder = getString(R.string.placeholder_unset)
        val systemNow = System.currentTimeMillis()
        binding.systemTimeValue.text = UiFormatters.formatDateTime(systemNow)
        val sample = latestSample
        if (sample == null) {
            binding.ntpTimeValue.text = placeholder
            binding.offsetValue.text = placeholder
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
                append(
                    getString(
                        R.string.template_log_meta,
                        lastRun.serverLabel,
                        UiFormatters.formatOffset(lastRun.offsetMillis),
                        UiFormatters.formatRtt(lastRun.roundTripMillis),
                    ),
                )
            }
        }
    }

    private fun renderHistoryLogs(entries: List<SyncLogEntry>) {
        binding.logsContainer.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        val subset = entries.take(16)
        if (subset.isEmpty()) {
            binding.logsContainer.addView(inflater.inflate(R.layout.item_log_entry, binding.logsContainer, false).apply {
                findViewById<android.widget.TextView>(R.id.logTitleValue).text = getString(R.string.empty_logs_title)
                findViewById<android.widget.TextView>(R.id.logTimeValue).text = ""
                findViewById<android.widget.TextView>(R.id.logMessageValue).text = getString(R.string.empty_logs_body)
                findViewById<android.widget.TextView>(R.id.logMetaValue).text = ""
            })
            return
        }
        subset.forEach { entry ->
            val itemView = inflater.inflate(R.layout.item_log_entry, binding.logsContainer, false)
            itemView.findViewById<android.widget.TextView>(R.id.logTitleValue).text = UiFormatters.logActionLabel(requireContext(), entry)
            itemView.findViewById<android.widget.TextView>(R.id.logTimeValue).text = UiFormatters.formatShortTime(entry.timestampMillis)
            itemView.findViewById<android.widget.TextView>(R.id.logMessageValue).text = entry.message
            itemView.findViewById<android.widget.TextView>(R.id.logMetaValue).text = UiFormatters.logMeta(requireContext(), entry)
            binding.logsContainer.addView(itemView)
        }
    }

    private fun setBusy(
        busy: Boolean,
        refreshLabel: String = getString(R.string.refresh_button),
        syncLabel: String = getString(R.string.sync_button),
    ) {
        this.busy = busy
        binding.refreshButton.isEnabled = !busy
        binding.syncButton.isEnabled = !busy
        binding.exactPermissionButton.isEnabled = !busy
        binding.refreshButton.text = if (busy) refreshLabel else getString(R.string.refresh_button)
        binding.syncButton.text = if (busy) syncLabel else getString(R.string.sync_button)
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
