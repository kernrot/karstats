package de.kernrot.carstats.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import com.google.android.material.slider.Slider
import de.kernrot.carstats.AppPreferences
import de.kernrot.carstats.R
import de.kernrot.carstats.databinding.FragmentSettingsBinding
import de.kernrot.carstats.ui.stats.StatsViewModel
import kotlin.math.roundToInt

class SettingsFragment : Fragment() {

    private val settingsViewModel: SettingsViewModel by viewModels()
    private val statsViewModel: StatsViewModel by activityViewModels()
    private var _binding: FragmentSettingsBinding? = null

    private val binding get() = _binding!!
    private var isUpdatingUiFromState = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        val root: View = binding.root

        val context = requireContext()
        val baseDpi = context.applicationContext.resources.displayMetrics.densityDpi

        settingsViewModel.load(context)

        settingsViewModel.endpointUrl.observe(viewLifecycleOwner) { url ->
            if (binding.editEndpointUrl.text?.toString() != url) {
                binding.editEndpointUrl.setText(url)
            }
        }

        settingsViewModel.contentScale.observe(viewLifecycleOwner) { scale ->
            val percent = (scale * 100f).roundToInt().coerceIn(50, 200)
            val snappedPercent = ((percent + 2) / 5) * 5
            isUpdatingUiFromState = true
            if (binding.sliderContentScale.value.roundToInt() != snappedPercent) {
                binding.sliderContentScale.value = snappedPercent.toFloat()
            }
            isUpdatingUiFromState = false
            updateScaleLabel(snappedPercent, baseDpi)
        }

        settingsViewModel.themeMode.observe(viewLifecycleOwner) { mode ->
            val targetId = when (mode) {
                AppPreferences.THEME_LIGHT -> R.id.button_theme_light
                AppPreferences.THEME_DARK -> R.id.button_theme_dark
                else -> R.id.button_theme_system
            }
            isUpdatingUiFromState = true
            if (binding.toggleThemeMode.checkedButtonId != targetId) {
                binding.toggleThemeMode.check(targetId)
            }
            isUpdatingUiFromState = false
        }

        // Auto-apply Design selection immediately
        binding.toggleThemeMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isUpdatingUiFromState) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.button_theme_light -> AppPreferences.THEME_LIGHT
                R.id.button_theme_dark -> AppPreferences.THEME_DARK
                else -> AppPreferences.THEME_SYSTEM
            }
            if (settingsViewModel.updateThemeMode(context, mode)) {
                AppPreferences.applyThemeMode(context)
            }
        }

        // Live preview label while dragging slider, auto-apply on release
        binding.sliderContentScale.addOnChangeListener { _, value, _ ->
            updateScaleLabel(value.roundToInt(), baseDpi)
        }
        binding.sliderContentScale.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit

            override fun onStopTrackingTouch(slider: Slider) {
                applyScalePercent(slider.value.roundToInt())
            }
        })

        // Auto-apply preset scale buttons immediately
        binding.buttonScale75.setOnClickListener { applyScalePercent(75) }
        binding.buttonScale100.setOnClickListener { applyScalePercent(100) }
        binding.buttonScale125.setOnClickListener { applyScalePercent(125) }
        binding.buttonScale150.setOnClickListener { applyScalePercent(150) }

        // Save Endpoint URL
        binding.buttonSaveSettings.setOnClickListener {
            val url = binding.editEndpointUrl.text?.toString().orEmpty()
            settingsViewModel.saveEndpointUrl(context, url)
            showStatus("Endpoint-URL gespeichert.")
        }

        // Reset all settings to defaults
        binding.buttonResetSettings.setOnClickListener {
            val result = settingsViewModel.reset(context)
            showStatus("Auf Standardwerte zurückgesetzt.")
            if (result.themeChanged) {
                AppPreferences.applyThemeMode(context)
            }
            if (result.scaleChanged) {
                requireActivity().recreate()
            }
        }

        // Bind live Web-Log and diagnostics
        statsViewModel.timeText.observe(viewLifecycleOwner) { binding.textDiagTime.text = it }
        statsViewModel.carInfoText.observe(viewLifecycleOwner) { binding.textDiagCarInfo.text = it }
        statsViewModel.chargeText.observe(viewLifecycleOwner) { binding.textDiagCharge.text = it }
        statsViewModel.speedText.observe(viewLifecycleOwner) { binding.textDiagSpeed.text = it }
        statsViewModel.gpsText.observe(viewLifecycleOwner) { binding.textDiagGps.text = it }
        statsViewModel.status2Text.observe(viewLifecycleOwner) { binding.textDiagAppStatus.text = it }
        statsViewModel.text.observe(viewLifecycleOwner) { binding.textDiagLog.text = it }

        return root
    }

    private fun applyScalePercent(percent: Int) {
        val clamped = percent.coerceIn(50, 200)
        if (binding.sliderContentScale.value.roundToInt() != clamped) {
            binding.sliderContentScale.value = clamped.toFloat()
        }
        val changed = settingsViewModel.updateContentScale(requireContext(), clamped / 100f)
        if (changed) {
            requireActivity().recreate()
        }
    }

    private fun showStatus(message: String) {
        binding.textSettingsStatus.text = message
        binding.textSettingsStatus.visibility = View.VISIBLE
    }

    private fun updateScaleLabel(percent: Int, baseDpi: Int) {
        val targetDpi = (baseDpi * (percent / 100f)).roundToInt().coerceAtLeast(120)
        binding.textScaleLabel.text = "Skalierung (Inhalte / DPI): $percent % ($targetDpi dpi)"
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
