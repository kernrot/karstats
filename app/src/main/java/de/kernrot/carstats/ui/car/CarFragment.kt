package de.kernrot.carstats.ui.car

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import de.kernrot.carstats.databinding.FragmentCarBinding
import kotlin.math.abs
import kotlin.math.roundToInt

class CarFragment : Fragment() {

    companion object {
        private const val MILES_PER_KM = 0.621371192
        private const val POWER_BAR_MAX_KW = 150f
    }

    private val carViewModel: CarViewModel by activityViewModels()
    private var _binding: FragmentCarBinding? = null
    private val binding get() = _binding!!
    private var gpsDetailsExpanded: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCarBinding.inflate(inflater, container, false)

        binding.cardGpsSpeed.setOnClickListener {
            gpsDetailsExpanded = !gpsDetailsExpanded
            binding.cardGpsDetails.visibility = if (gpsDetailsExpanded) View.VISIBLE else View.GONE
            binding.textGpsCardLabel.text = if (gpsDetailsExpanded) "GPS ▴" else "GPS ▾"
        }

        binding.buttonResetTrip.setOnClickListener {
            carViewModel.resetTrip()
        }

        carViewModel.uiState.observe(viewLifecycleOwner) { state ->
            renderState(state)
        }

        return binding.root
    }

    private fun renderState(state: CarUiState) {
        val unit = state.distanceUnitLabel
        val speedUnit = if (state.useMiles) "mph" else "km/h"
        val distFactor = if (state.useMiles) MILES_PER_KM else 1.0

        // Header
        binding.textCarTitle.text = state.vehicleTitle
        val tempText = state.outsideTempC?.let {
            val prefix = if (state.temperatureSource.symbol.isNotEmpty()) "${state.temperatureSource.symbol} " else ""
            "$prefix%.1f °C".format(it)
        } ?: "— °C"
        binding.textCarHeaderStatus.text = tempText

        // Top Speed Cards (Vehicle and GPS)
        val speedFactor = if (state.useMiles) 2.2369363f else 3.6f
        binding.textVehicleSpeed.text = state.speedMs?.let {
            "%.1f %s".format(abs(it) * speedFactor, speedUnit)
        } ?: "— $speedUnit"
        binding.textGpsSpeed.text = state.gpsSpeedMs?.let {
            "%.1f %s".format(abs(it) * speedFactor, speedUnit)
        } ?: "-.- $speedUnit"

        // Expandable GPS Details content
        binding.textGpsDetailsContent.text = buildString {
            val latStr = state.gpsLatitude?.let { "%.6f".format(it) } ?: "—"
            val lonStr = state.gpsLongitude?.let { "%.6f".format(it) } ?: "—"
            val accStr = state.gpsLocationAccuracyM?.let { "±%.1f m".format(it) } ?: "—"
            val altStr = state.gpsAltitudeM?.let { "%.1f m".format(it) } ?: "—"
            val spdMsStr = state.gpsSpeedMs?.let { "%.2f m/s".format(it) } ?: "—"
            val spdAccStr = state.gpsSpeedAccuracyMs?.let { "±%.2f m/s".format(it) } ?: "—"
            appendLine("Position: $latStr, $lonStr ($accStr)")
            appendLine("Höhe: $altStr")
            appendLine("Geschwindigkeit: $spdMsStr ($spdAccStr)")
            append("Letztes Signal: ${state.gpsTimeLabel}")
        }

        // Power and Consumption
        val power = state.powerKw
        if (power != null) {
            val modeText = when {
                state.chargePortConnected == true -> "Laden"
                power > 0.2f -> "Rekuperation"
                power < -0.2f -> "Verbrauch"
                else -> "Leerlauf"
            }
            binding.textPowerMode.text = modeText
            binding.textLivePower.text = "%+.1f kW".format(power)
            val progress = ((abs(power) / POWER_BAR_MAX_KW) * 100f).roundToInt().coerceIn(0, 100)
            binding.progressPower.progress = progress
        } else {
            binding.textPowerMode.text = "—"
            binding.textLivePower.text = "— kW"
            binding.progressPower.progress = 0
        }

        binding.textInstConsumption.text = state.instConsumptionPer100?.let {
            "%.1f kWh/100 %s".format(it, unit)
        } ?: "— kWh/100 $unit"

        // Battery and Charging
        binding.textSoc.text = state.socPercent?.let { "%.1f %%".format(it) } ?: "— %"
        binding.progressSoc.progress = state.socPercent?.roundToInt()?.coerceIn(0, 100) ?: 0

        val levelStr = state.batteryLevelKwh?.let { "%.1f".format(it) } ?: "—"
        val capStr = state.batteryCapacityKwh?.let { "%.1f".format(it) } ?: "—"
        binding.textBatteryKwh.text = "$levelStr / $capStr kWh"

        binding.textRange.text = state.rangeKm?.let {
            "%.0f %s".format(it * distFactor, unit)
        } ?: "— $unit"

        binding.textChargePortStatus.text = when (state.chargePortConnected) {
            true -> "Ladeanschluss: Verbunden"
            false -> "Ladeanschluss: Getrennt"
            null -> "Ladeanschluss: —"
        }

        if (state.chargePortConnected == true) {
            binding.layoutChargingSession.visibility = View.VISIBLE
            val socDeltaText = if (state.socPercent != null && state.chargeSessionStartSoc != null) {
                " · SoC %+.1f %%".format(state.socPercent - state.chargeSessionStartSoc)
            } else {
                ""
            }
            binding.textChargingSessionDetails.text =
                "Geladen: %.2f kWh · Dauer: %s%s".format(
                    state.chargeSessionEnergyKwh,
                    formatDuration(state.chargeSessionDurationMs),
                    socDeltaText,
                )
        } else {
            binding.layoutChargingSession.visibility = View.GONE
        }

        // Trip
        binding.textTripDistance.text = "%.2f %s".format(state.tripDistanceKm * distFactor, unit)
        binding.textTripDuration.text = formatDuration(state.tripDriveTimeMs)
        binding.textTripAvgSpeed.text = state.tripAvgSpeedKmh?.let {
            "%.1f %s".format(it, speedUnit)
        } ?: "— $speedUnit"
        binding.textTripAvgConsumption.text = state.tripAvgConsumptionPer100?.let {
            "%.1f kWh/100 %s".format(it, unit)
        } ?: "— kWh/100 $unit"
        binding.textTripUsedEnergy.text = "%.2f kWh".format(state.tripUsedEnergyKwh)
        binding.textTripRecuperatedEnergy.text = "%.2f kWh".format(state.tripRecuperatedEnergyKwh)

        // Distraction optimization: disable reset while vehicle is moving
        binding.buttonResetTrip.isEnabled = !state.isDriving
        binding.buttonResetTrip.alpha = if (state.isDriving) 0.45f else 1.0f

        // Metadata
        binding.textVehicleMetadata.text = buildString {
            appendLine("Hersteller / Modell: ${state.make} / ${state.model} (${state.modelYear})")
            if (!state.dimensionsAndWeight.isNullOrBlank()) {
                appendLine("Maße / Masse: ${state.dimensionsAndWeight}")
            }
            if (!state.tireInfo.isNullOrBlank()) {
                appendLine("Reifen: ${state.tireInfo}")
            }
            appendLine("Zündung: ${state.ignitionLabel} · Gang: ${state.gearLabel}")
            appendLine("Antriebsart: ${state.fuelTypes}")
            appendLine("Ladeanschlüsse: ${state.connectorTypes}")
            append("Anzeigeeinheit: ${if (state.useMiles) "Meilen (mi)" else "Kilometer (km)"}")
        }
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
