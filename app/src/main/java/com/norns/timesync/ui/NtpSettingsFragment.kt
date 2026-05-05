package com.norns.timesync.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import com.norns.timesync.data.AppPreferences
import com.norns.timesync.data.NtpPreset
import com.norns.timesync.data.SystemNtpState
import com.norns.timesync.databinding.FragmentNtpSettingsBinding
import com.norns.timesync.sync.TimeSyncRepository
import kotlinx.coroutines.launch

class NtpSettingsFragment : Fragment() {

    private var _binding: FragmentNtpSettingsBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: TimeSyncRepository
    private var busy: Boolean = false
    private var internalEditUpdate: Boolean = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentNtpSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = TimeSyncRepository(requireContext())
        setupPresetChips(repository.presets())
        binding.serverEdit.setText(repository.currentServerSpec())
        binding.serverEdit.doAfterTextChanged {
            if (internalEditUpdate) return@doAfterTextChanged
            val currentValue = currentServerSpec()
            repository.updateServerSpec(currentValue)
            renderPresetSelection(currentValue)
        }
        binding.applyNtpButton.setOnClickListener {
            if (!busy) viewLifecycleOwner.lifecycleScope.launch { applySystemNtp() }
        }
        binding.restoreNtpButton.setOnClickListener {
            if (!busy) viewLifecycleOwner.lifecycleScope.launch { restoreSystemNtp() }
        }
        binding.refreshSystemStateButton.setOnClickListener {
            if (!busy) viewLifecycleOwner.lifecycleScope.launch { refreshSystemState(interactivePermission = true, showFeedback = true) }
        }
        binding.refreshSystemNetworkTimeButton.setOnClickListener {
            if (!busy) viewLifecycleOwner.lifecycleScope.launch { refreshSystemNetworkTime() }
        }
        renderPresetSelection(repository.currentServerSpec())
        viewLifecycleOwner.lifecycleScope.launch {
            refreshSystemState(interactivePermission = false, showFeedback = false)
        }
    }

    override fun onResume() {
        super.onResume()
        val currentServer = repository.currentServerSpec()
        if (binding.serverEdit.text?.toString() != currentServer) {
            internalEditUpdate = true
            binding.serverEdit.setText(currentServer)
            binding.serverEdit.setSelection(currentServer.length)
            internalEditUpdate = false
        }
        renderPresetSelection(currentServer)
        viewLifecycleOwner.lifecycleScope.launch {
            refreshSystemState(interactivePermission = false, showFeedback = false)
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun setupPresetChips(presets: List<NtpPreset>) {
        binding.presetGroup.removeAllViews()
        presets.forEach { preset ->
            val chip = Chip(requireContext()).apply {
                text = preset.name
                isCheckable = true
                setEnsureMinTouchTargetSize(false)
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    androidx.core.content.ContextCompat.getColor(requireContext(), com.norns.timesync.R.color.glass_surface),
                )
                setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), com.norns.timesync.R.color.ink_deep))
                setOnClickListener {
                    internalEditUpdate = true
                    binding.serverEdit.setText(preset.serverSpec)
                    binding.serverEdit.setSelection(preset.serverSpec.length)
                    internalEditUpdate = false
                    repository.updateServerSpec(preset.serverSpec)
                    renderPresetNote(preset)
                }
            }
            binding.presetGroup.addView(chip)
        }
    }

    private suspend fun applySystemNtp() {
        setBusy(true, "写入中...", "还原默认 NTP")
        try {
            repository.updateServerSpec(currentServerSpec())
            val result = repository.applySystemNtpOverride(interactivePermission = true)
            refreshSystemState(interactivePermission = false, showFeedback = false)
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun restoreSystemNtp() {
        setBusy(true, "改写系统 NTP", "还原中...")
        try {
            val result = repository.restoreSystemNtpOverride(interactivePermission = true)
            refreshSystemState(interactivePermission = false, showFeedback = false)
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun refreshSystemNetworkTime() {
        setBusy(true, "改写系统 NTP", "还原默认 NTP")
        try {
            val result = repository.refreshSystemNetworkTime(interactivePermission = true)
            refreshSystemState(interactivePermission = false, showFeedback = false)
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun refreshSystemState(interactivePermission: Boolean, showFeedback: Boolean) {
        setBusy(true, "改写系统 NTP", "还原默认 NTP")
        try {
            val state = repository.refreshSystemNtpState(interactivePermission)
            renderSystemState(state)
            if (showFeedback) {
                showMessage("系统 NTP 状态已更新")
            }
        } finally {
            setBusy(false)
        }
    }

    private fun renderSystemState(state: SystemNtpState) {
        binding.activeSourceValue.text = state.activeSource
        binding.activeServersValue.text = state.activeServerUris.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "未读取到活动服务器"
        binding.overrideValue.text = if (state.overrideSpec.isBlank()) "当前没有 Settings.Global.NTP_SERVER 覆写" else state.overrideSpec
        binding.autoTimeValue.text = when (state.autoTimeEnabled) {
            true -> "已开启"
            false -> "已关闭"
            null -> "未知"
        }
        binding.timeoutValue.text = state.timeoutMillis?.let { "$it ms" } ?: "未设置"
        binding.lastSuccessfulValue.text = state.lastSuccessfulServerUri ?: "暂无"
        binding.cacheAgeValue.text = state.cacheAgeDescription ?: "暂无"
        binding.stateSummaryValue.text = state.summary
        binding.rawDumpValue.text = state.rawDump.ifBlank { state.summary }
    }

    private fun renderPresetSelection(currentServer: String) {
        val presets = repository.presets()
        val matchedPreset = presets.firstOrNull { it.serverSpec == currentServer }
        renderPresetNote(matchedPreset)
        for (index in 0 until binding.presetGroup.childCount) {
            val chip = binding.presetGroup.getChildAt(index) as Chip
            chip.isChecked = matchedPreset?.name == chip.text
        }
    }

    private fun renderPresetNote(preset: NtpPreset?) {
        binding.presetNoteValue.text = when {
            preset == null -> "自定义服务器。支持单个地址或用 | 分隔的多服务器列表。"
            preset.caution.isNullOrBlank() -> preset.note
            else -> preset.note + "\n" + preset.caution
        }
    }

    private fun currentServerSpec(): String {
        val value = binding.serverEdit.text?.toString()?.trim().orEmpty().ifBlank { AppPreferences.DEFAULT_SERVER_SPEC }
        repository.updateServerSpec(value)
        return value
    }

    private fun setBusy(
        busy: Boolean,
        applyLabel: String = "改写系统 NTP",
        restoreLabel: String = "还原默认 NTP",
    ) {
        this.busy = busy
        binding.applyNtpButton.isEnabled = !busy
        binding.restoreNtpButton.isEnabled = !busy
        binding.refreshSystemStateButton.isEnabled = !busy
        binding.refreshSystemNetworkTimeButton.isEnabled = !busy
        binding.applyNtpButton.text = if (busy) applyLabel else "改写系统 NTP"
        binding.restoreNtpButton.text = if (busy) restoreLabel else "还原默认 NTP"
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
    }
}
