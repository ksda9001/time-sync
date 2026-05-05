package com.norns.timesync.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import com.norns.timesync.R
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
                text = getString(preset.nameRes)
                tag = preset.id
                isCheckable = true
                setEnsureMinTouchTargetSize(false)
                chipBackgroundColor = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.glass_surface))
                setTextColor(ContextCompat.getColor(requireContext(), R.color.ink_deep))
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
        setBusy(true, applyLabel = getString(R.string.button_applying))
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
        setBusy(true, restoreLabel = getString(R.string.button_restoring))
        try {
            val result = repository.restoreSystemNtpOverride(interactivePermission = true)
            refreshSystemState(interactivePermission = false, showFeedback = false)
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun refreshSystemNetworkTime() {
        setBusy(true, applyLabel = getString(R.string.refresh_system_network_time_button))
        try {
            val result = repository.refreshSystemNetworkTime(interactivePermission = true)
            refreshSystemState(interactivePermission = false, showFeedback = false)
            showMessage(result.message)
        } finally {
            setBusy(false)
        }
    }

    private suspend fun refreshSystemState(interactivePermission: Boolean, showFeedback: Boolean) {
        setBusy(true, applyLabel = getString(R.string.refresh_system_state_button))
        try {
            val state = repository.refreshSystemNtpState(interactivePermission)
            renderSystemState(state)
            if (showFeedback) {
                showMessage(getString(R.string.message_system_ntp_state_updated))
            }
        } finally {
            setBusy(false)
        }
    }

    private fun renderSystemState(state: SystemNtpState) {
        binding.activeSourceValue.text = state.activeSource
        binding.activeServersValue.text = state.activeServerUris.takeIf { it.isNotEmpty() }?.joinToString("\n")
            ?: getString(R.string.message_no_active_servers)
        binding.overrideValue.text = if (state.overrideSpec.isBlank()) getString(R.string.message_no_override) else state.overrideSpec
        binding.autoTimeValue.text = when (state.autoTimeEnabled) {
            true -> getString(R.string.label_enabled)
            false -> getString(R.string.label_disabled)
            null -> getString(R.string.label_unknown)
        }
        binding.timeoutValue.text = state.timeoutMillis?.let { getString(R.string.template_timeout_millis, it) }
            ?: getString(R.string.label_not_set)
        binding.lastSuccessfulValue.text = state.lastSuccessfulServerUri ?: getString(R.string.label_none_yet)
        binding.cacheAgeValue.text = state.cacheAgeDescription ?: getString(R.string.label_none_yet)
        binding.stateSummaryValue.text = state.summary
        binding.rawDumpValue.text = state.rawDump.ifBlank { state.summary }
    }

    private fun renderPresetSelection(currentServer: String) {
        val presets = repository.presets()
        val matchedPreset = presets.firstOrNull { it.serverSpec == currentServer }
        renderPresetNote(matchedPreset)
        for (index in 0 until binding.presetGroup.childCount) {
            val chip = binding.presetGroup.getChildAt(index) as Chip
            chip.isChecked = matchedPreset?.id == chip.tag
        }
    }

    private fun renderPresetNote(preset: NtpPreset?) {
        binding.presetNoteValue.text = when {
            preset == null -> getString(R.string.message_custom_server_note)
            preset.cautionRes == null -> getString(preset.noteRes)
            else -> getString(preset.noteRes) + "\n" + getString(preset.cautionRes)
        }
    }

    private fun currentServerSpec(): String {
        val value = binding.serverEdit.text?.toString()?.trim().orEmpty().ifBlank { AppPreferences.DEFAULT_SERVER_SPEC }
        repository.updateServerSpec(value)
        return value
    }

    private fun setBusy(
        busy: Boolean,
        applyLabel: String = getString(R.string.apply_ntp_button),
        restoreLabel: String = getString(R.string.restore_ntp_button),
    ) {
        this.busy = busy
        binding.applyNtpButton.isEnabled = !busy
        binding.restoreNtpButton.isEnabled = !busy
        binding.refreshSystemStateButton.isEnabled = !busy
        binding.refreshSystemNetworkTimeButton.isEnabled = !busy
        binding.applyNtpButton.text = if (busy) applyLabel else getString(R.string.apply_ntp_button)
        binding.restoreNtpButton.text = if (busy) restoreLabel else getString(R.string.restore_ntp_button)
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
    }
}
