package de.kernrot.carstats.ui.log

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.button.MaterialButton
import de.kernrot.carstats.R
import de.kernrot.carstats.databinding.FragmentLogBinding
import kotlin.math.roundToInt

class LogFragment : Fragment() {

    private val logViewModel: LogViewModel by activityViewModels()
    private var _binding: FragmentLogBinding? = null
    private val binding get() = _binding!!

    private var lastRenderedSensorKeys: List<String> = emptyList()
    private var lastRenderedSelectedKeys: Set<String> = emptySet()
    private var lastRenderedRecordingFlag: Boolean? = null
    private var lastRenderedLogFiles: List<String> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLogBinding.inflate(inflater, container, false)

        binding.sliderLogDuration.addOnChangeListener { _, value, fromUser ->
            val minutes = value.roundToInt()
            binding.textDurationLabel.text = "Zeitspanne: $minutes min"
            if (fromUser) {
                logViewModel.setDurationMinutes(minutes)
            }
        }

        binding.buttonDur1.setOnClickListener { logViewModel.setDurationMinutes(1) }
        binding.buttonDur5.setOnClickListener { logViewModel.setDurationMinutes(5) }
        binding.buttonDur15.setOnClickListener { logViewModel.setDurationMinutes(15) }
        binding.buttonDur30.setOnClickListener { logViewModel.setDurationMinutes(30) }

        binding.buttonStartLog.setOnClickListener { logViewModel.startRecording() }
        binding.buttonStopLog.setOnClickListener { logViewModel.stopRecording() }
        binding.buttonCloseReview.setOnClickListener { logViewModel.closeReview() }

        binding.buttonSelectAllSensors.setOnClickListener { logViewModel.selectAllSensors() }
        binding.buttonClearSensors.setOnClickListener { logViewModel.clearSelectedSensors() }
        binding.buttonRefreshSensors.setOnClickListener { logViewModel.refreshSensors() }

        logViewModel.uiState.observe(viewLifecycleOwner) { state ->
            renderState(state)
        }

        return binding.root
    }

    override fun onResume() {
        super.onResume()
        logViewModel.refreshSensors()
    }

    private fun renderState(state: LogUiState) {
        // Duration controls
        if (binding.sliderLogDuration.value.roundToInt() != state.durationMinutes) {
            binding.sliderLogDuration.value = state.durationMinutes.toFloat()
        }
        binding.textDurationLabel.text = "Zeitspanne: ${state.durationMinutes} min"
        binding.sliderLogDuration.isEnabled = !state.isRecording
        binding.buttonDur1.isEnabled = !state.isRecording
        binding.buttonDur5.isEnabled = !state.isRecording
        binding.buttonDur15.isEnabled = !state.isRecording
        binding.buttonDur30.isEnabled = !state.isRecording

        // Recording state
        binding.buttonStartLog.isEnabled = !state.isRecording && state.selectedSensorKeys.isNotEmpty()
        binding.buttonStopLog.isEnabled = state.isRecording

        if (state.isRecording) {
            val pct = if (state.targetDurationMs > 0L) {
                ((state.elapsedMs * 100L) / state.targetDurationMs).toInt().coerceIn(0, 100)
            } else {
                0
            }
            binding.progressRecording.progress = pct
            val timeStr = "${formatTime(state.elapsedMs)} / ${formatTime(state.targetDurationMs)}"
            binding.textLogHeaderStatus.text = "REC · $timeStr"
            binding.textLogStatus.text = "Aufnahme läuft: $timeStr · ${state.sampleCount} Samples · ${state.samplingIntervalMs} ms"

            binding.cardLiveChart.visibility = View.VISIBLE
            binding.chartLive.setSeries(state.liveSeries)
            renderChartLegend(binding.liveChartLegendContainer, state.liveSeries)
        } else {
            binding.progressRecording.progress = 0
            binding.textLogHeaderStatus.text = "Bereit"
            binding.textLogStatus.text = state.statusMessage
            binding.cardLiveChart.visibility = View.GONE
        }

        // Active review card
        val review = state.activeReview
        if (review != null) {
            binding.cardLogReview.visibility = View.VISIBLE
            binding.textReviewTitle.text = "AUSWERTUNG: ${review.fileName}"
            binding.textReviewSubtitle.text = "${review.totalLines} Samples"
            binding.chartReview.setSeries(review.series)
            renderChartLegend(binding.reviewChartLegendContainer, review.series)
            binding.textReviewContent.text = review.previewText
        } else {
            binding.cardLogReview.visibility = View.GONE
        }

        // Saved logs list (re-render only when file list changes)
        binding.textSavedLogsCount.text = "${state.savedLogs.size} Dateien"
        val currentLogIds = state.savedLogs.map { "${it.fileName}:${it.sampleCount}:${it.sizeBytes}" }
        if (currentLogIds != lastRenderedLogFiles) {
            lastRenderedLogFiles = currentLogIds
            renderSavedLogs(state.savedLogs)
        }

        // Sensor selection list (re-render only when list, selection, or recording state changes)
        binding.textSelectedSensorsCount.text = "${state.selectedSensorKeys.size} gewählt"
        binding.buttonSelectAllSensors.isEnabled = !state.isRecording
        binding.buttonClearSensors.isEnabled = !state.isRecording
        binding.buttonRefreshSensors.isEnabled = !state.isRecording

        val currentSensorKeys = state.availableSensors.map { "${it.key}:${it.isActive}:${it.frequencyClass.storageKey}" }
        if (currentSensorKeys != lastRenderedSensorKeys ||
            state.selectedSensorKeys != lastRenderedSelectedKeys ||
            state.isRecording != lastRenderedRecordingFlag
        ) {
            lastRenderedSensorKeys = currentSensorKeys
            lastRenderedSelectedKeys = state.selectedSensorKeys
            lastRenderedRecordingFlag = state.isRecording
            renderSensorCheckboxes(state.availableSensors, state.selectedSensorKeys, state.isRecording)
        }
    }

    private fun renderChartLegend(container: LinearLayout, seriesList: List<LogChartSeries>) {
        container.removeAllViews()
        val context = requireContext()
        val density = resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)

        seriesList.forEachIndexed { index, series ->
            val color = LogChartView.SERIES_COLORS[index % LogChartView.SERIES_COLORS.size]
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (3 * density).toInt(), 0, (3 * density).toInt())
            }

            val swatch = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (12 * density).toInt(),
                    (12 * density).toInt()
                ).apply {
                    marginEnd = (8 * density).toInt()
                }
                setBackgroundColor(color)
            }

            val label = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = series.label
                setTextColor(textPrimary)
                textSize = 13f
            }

            val range = TextView(context).apply {
                text = formatSeriesRange(series)
                setTextColor(textSecondary)
                textSize = 12f
            }

            row.addView(swatch)
            row.addView(label)
            row.addView(range)
            container.addView(row)
        }
    }

    private fun renderSavedLogs(logs: List<SavedLogEntry>) {
        val container = binding.savedLogsContainer
        container.removeAllViews()
        val context = requireContext()

        if (logs.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Noch keine Logs gespeichert."
                setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                textSize = 14f
                setPadding(0, 8, 0, 8)
            }
            container.addView(empty)
            return
        }

        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)
        val borderColor = ContextCompat.getColor(context, R.color.border_subtle)
        val density = resources.displayMetrics.density

        logs.forEachIndexed { index, entry ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            }

            val infoCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                isFocusable = true
                setOnClickListener { logViewModel.openLogForReview(entry.file) }
            }

            val nameView = TextView(context).apply {
                text = entry.fileName
                setTextColor(textPrimary)
                textSize = 15f
            }
            val metaView = TextView(context).apply {
                val kb = (entry.sizeBytes / 1024.0)
                text = "${entry.createdLabel} · ${entry.sampleCount} Samples · %.1f KB".format(kb)
                setTextColor(textSecondary)
                textSize = 12f
            }
            infoCol.addView(nameView)
            infoCol.addView(metaView)

            val reviewBtn = MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "Ansehen"
                textSize = 12f
                setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (6 * density).toInt()
                }
                setOnClickListener { logViewModel.openLogForReview(entry.file) }
            }

            val deleteBtn = MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "Löschen"
                textSize = 12f
                setTextColor(textSecondary)
                setOnClickListener { logViewModel.deleteLog(entry.file) }
            }

            row.addView(infoCol)
            row.addView(reviewBtn)
            row.addView(deleteBtn)
            container.addView(row)

            if (index != logs.lastIndex) {
                val divider = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(borderColor)
                    alpha = 0.45f
                }
                container.addView(divider)
            }
        }
    }

    private fun renderSensorCheckboxes(
        sensors: List<LogSensorOption>,
        selectedKeys: Set<String>,
        isRecording: Boolean,
    ) {
        val container = binding.sensorSelectionContainer
        container.removeAllViews()
        val context = requireContext()

        if (sensors.isEmpty()) {
            val empty = TextView(context).apply {
                text = "Keine Sensoren gefunden. Auf Aktualisieren tippen."
                setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                textSize = 14f
                setPadding(0, 8, 0, 8)
            }
            container.addView(empty)
            return
        }

        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val textMuted = ContextCompat.getColor(context, R.color.text_muted)
        val accentColor = ContextCompat.getColor(context, R.color.accent_primary)
        val borderColor = ContextCompat.getColor(context, R.color.border_subtle)
        val density = resources.displayMetrics.density

        val activeSensors = sensors.filter { it.isActive }
        val inactiveSensors = sensors.filter { !it.isActive }

        fun addSectionHeader(title: String, color: Int, topPadDp: Int) {
            val header = TextView(context).apply {
                text = title
                setTextColor(color)
                textSize = 12f
                letterSpacing = 0.04f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, (topPadDp * density).toInt(), 0, (4 * density).toInt())
            }
            container.addView(header)
        }

        fun addCheckbox(option: LogSensorOption, dimmed: Boolean) {
            val freqLabel = if (option.frequencyClass != de.kernrot.carstats.SensorFrequencyClass.UNKNOWN) {
                " · ${option.frequencyClass.label}"
            } else {
                ""
            }
            val cb = CheckBox(context).apply {
                text = "[${option.category}$freqLabel] ${option.label}"
                setTextColor(if (dimmed) textMuted else textPrimary)
                textSize = 14f
                alpha = if (dimmed) 0.7f else 1.0f
                isChecked = option.key in selectedKeys
                isEnabled = !isRecording
                setOnCheckedChangeListener { _, _ ->
                    logViewModel.toggleSensorSelection(option.key)
                }
            }
            container.addView(cb)
        }

        addSectionHeader("AKTIVE SENSOREN (${activeSensors.size})", accentColor, 2)
        if (activeSensors.isEmpty()) {
            val emptyActive = TextView(context).apply {
                text = "Keine aktiven Sensoren."
                setTextColor(textMuted)
                textSize = 13f
                setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
            }
            container.addView(emptyActive)
        } else {
            activeSensors.forEach { addCheckbox(it, dimmed = false) }
        }

        val divider = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (1 * density).toInt().coerceAtLeast(1)
            ).apply {
                topMargin = (10 * density).toInt()
                bottomMargin = (4 * density).toInt()
            }
            setBackgroundColor(borderColor)
            alpha = 0.6f
        }
        container.addView(divider)

        addSectionHeader("INAKTIVE SENSOREN (${inactiveSensors.size})", textMuted, 6)
        if (inactiveSensors.isEmpty()) {
            val emptyInactive = TextView(context).apply {
                text = "Keine inaktiven Sensoren."
                setTextColor(textMuted)
                textSize = 13f
                setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
            }
            container.addView(emptyInactive)
        } else {
            inactiveSensors.forEach { addCheckbox(it, dimmed = true) }
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d".format(minutes, seconds)
    }

    override fun onDestroyView() {
        lastRenderedSensorKeys = emptyList()
        lastRenderedSelectedKeys = emptySet()
        lastRenderedRecordingFlag = null
        lastRenderedLogFiles = emptyList()
        _binding = null
        super.onDestroyView()
    }
}
