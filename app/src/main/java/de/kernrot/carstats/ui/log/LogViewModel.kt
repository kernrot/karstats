package de.kernrot.carstats.ui.log

import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.AppPreferences
import de.kernrot.carstats.SensorFrequencyClass
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min

data class LogSensorOption(
    val key: String,
    val label: String,
    val category: String,
    val isActive: Boolean = true,
    val frequencyClass: SensorFrequencyClass = SensorFrequencyClass.UNKNOWN,
)

data class SavedLogEntry(
    val fileName: String,
    val file: File,
    val sampleCount: Int,
    val sizeBytes: Long,
    val createdLabel: String,
)

data class LogReviewData(
    val fileName: String,
    val totalLines: Int,
    val previewText: String,
    val file: File,
    val series: List<LogChartSeries> = emptyList(),
)

data class LogUiState(
    val availableSensors: List<LogSensorOption> = emptyList(),
    val selectedSensorKeys: Set<String> = emptySet(),
    val durationMinutes: Int = 5,
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val targetDurationMs: Long = 5 * 60_000L,
    val samplingIntervalMs: Long = 250L,
    val sampleCount: Int = 0,
    val statusMessage: String = "Sensoren wählen und Aufnahme starten.",
    val liveSeries: List<LogChartSeries> = emptyList(),
    val savedLogs: List<SavedLogEntry> = emptyList(),
    val activeReview: LogReviewData? = null,
)

class LogViewModel : ViewModel() {

    companion object {
        const val MIN_DURATION_MINUTES = 1
        const val MAX_DURATION_MINUTES = 30
        private const val MIN_SAMPLING_INTERVAL_MS = 10L // max 100 Hz (0.01 s)
        private const val DEFAULT_SAMPLING_INTERVAL_MS = 50L // 20 Hz default when no reference yet
        private const val MAX_SAMPLING_INTERVAL_MS = 1000L
        private const val MAX_CAR_CALLBACK_HZ = 100f
        private const val DISK_FLUSH_INTERVAL_MS = 1000L
        private const val UI_PUBLISH_INTERVAL_MS = 500L
        private const val MAX_LIVE_CHART_POINTS = 1200
        private const val MAX_PREVIEW_LINES = 300
        private val NUMBER_REGEX = Regex("[-+]?\\d+(?:\\.\\d+)?")
    }

    private val _uiState = MutableLiveData(LogUiState())
    val uiState: LiveData<LogUiState> = _uiState

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val stateLock = Any()

    private val fileTimestampFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    private val displayTimestampFormatter = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm:ss")
    private val rowTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var car: CarWrapper? = null

    @Volatile
    private var sensors: SensorWrapper? = null

    @Volatile
    private var gps: GpsWrapper? = null

    private var availableSensors: List<LogSensorOption> = emptyList()
    private val selectedKeys = linkedSetOf<String>()
    private var durationMinutes: Int = 5

    // Active recording state
    private var isRecording: Boolean = false
    private var recordingStartMs: Long = 0L
    private var targetDurationMs: Long = 5 * 60_000L
    private var samplingIntervalMs: Long = DEFAULT_SAMPLING_INTERVAL_MS
    private var lastUiPublishMs: Long = 0L
    private var lastFlushMs: Long = 0L
    private var sampleCount: Int = 0
    private var recordingSensors: List<LogSensorOption> = emptyList()
    private var selectedCarTargets: List<Triple<String, Int, Int>> = emptyList()
    private val latestCarPushValues = ConcurrentHashMap<String, String>()
    private var activeCarManager: CarPropertyManager? = null
    private var logCarCallbackRegistered: Boolean = false
    private var activeLogFile: File? = null
    private var activeWriter: BufferedWriter? = null
    private var recordingFuture: ScheduledFuture<*>? = null
    private val liveSeriesBuffers = linkedMapOf<String, MutableList<LogChartPoint>>()

    private val logCarCallback = object : CarPropertyManager.CarPropertyEventCallback {
        override fun onChangeEvent(value: CarPropertyValue<*>) {
            if (value.status != CarPropertyValue.STATUS_AVAILABLE || value.value == null) return
            val key = "car:${value.propertyId}:${value.areaId}"
            val formatted = car?.formatPropertyValue(value.value) ?: value.value.toString()
            latestCarPushValues[key] = formatted
        }

        override fun onErrorEvent(propId: Int, zone: Int) = Unit
    }

    private var statusMessage: String = "Sensoren wählen und Aufnahme starten."
    private var savedLogs: List<SavedLogEntry> = emptyList()
    private var activeReview: LogReviewData? = null

    fun init(context: Context, car: CarWrapper, sensors: SensorWrapper, gps: GpsWrapper) {
        this.appContext = context.applicationContext
        this.car = car
        this.sensors = sensors
        this.gps = gps
        scheduler.execute {
            refreshAvailableSensorsInternal()
            refreshSavedLogsInternal()
            publishState()
        }
    }

    fun refreshSensors() {
        scheduler.execute {
            synchronized(stateLock) {
                if (isRecording) return@execute
            }
            refreshAvailableSensorsInternal()
            publishState()
        }
    }

    fun setDurationMinutes(minutes: Int) {
        synchronized(stateLock) {
            if (isRecording) return
            durationMinutes = minutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
            targetDurationMs = durationMinutes * 60_000L
        }
        publishState()
    }

    fun toggleSensorSelection(key: String) {
        synchronized(stateLock) {
            if (isRecording) return
            if (key in selectedKeys) {
                selectedKeys.remove(key)
            } else {
                selectedKeys.add(key)
            }
        }
        publishState()
    }

    fun selectAllSensors() {
        synchronized(stateLock) {
            if (isRecording) return
            selectedKeys.clear()
            val active = availableSensors.filter { it.isActive }
            val target = active.ifEmpty { availableSensors }
            target.forEach { selectedKeys.add(it.key) }
        }
        publishState()
    }

    fun clearSelectedSensors() {
        synchronized(stateLock) {
            if (isRecording) return
            selectedKeys.clear()
        }
        publishState()
    }

    fun startRecording() {
        scheduler.execute {
            val ctx = appContext ?: return@execute
            synchronized(stateLock) {
                if (isRecording) return@execute
                val chosen = availableSensors.filter { it.key in selectedKeys }
                if (chosen.isEmpty()) {
                    statusMessage = "Bitte mindestens einen Sensor auswählen."
                    publishStateLocked()
                    return@execute
                }

                val savedIntervals = AppPreferences.getAllFastestIntervals(ctx)
                val savedClasses = AppPreferences.getAllFrequencyClasses(ctx)
                val minKnownInterval = chosen.mapNotNull { sensor ->
                    val lookupKey = when (sensor.key) {
                        "gps:lat", "gps:lon" -> "gps:pos"
                        else -> sensor.key
                    }
                    val fromMs = savedIntervals[lookupKey]
                    val fromClass = savedClasses[lookupKey]
                        ?.takeIf { it != SensorFrequencyClass.UNKNOWN }
                        ?.intervalMs
                    when {
                        fromMs != null && fromClass != null -> min(fromMs, fromClass)
                        fromMs != null -> fromMs
                        else -> fromClass
                    }
                }.minOrNull()
                val optimalIntervalMs = (minKnownInterval ?: DEFAULT_SAMPLING_INTERVAL_MS)
                    .coerceIn(MIN_SAMPLING_INTERVAL_MS, MAX_SAMPLING_INTERVAL_MS)

                val logDir = getLogsDir(ctx)
                val fileName = "log_${LocalDateTime.now().format(fileTimestampFormatter)}.csv"
                val file = File(logDir, fileName)

                try {
                    val writer = BufferedWriter(FileWriter(file, false), 65_536)
                    val headerCols = mutableListOf("timestamp", "elapsed_s")
                    chosen.forEach { headerCols.add(escapeCsv(it.label)) }
                    writer.write(headerCols.joinToString(","))
                    writer.newLine()
                    writer.flush()

                    activeLogFile = file
                    activeWriter = writer
                    recordingSensors = chosen
                    selectedCarTargets = chosen.mapNotNull { option ->
                        if (!option.key.startsWith("car:")) return@mapNotNull null
                        val parts = option.key.split(":")
                        if (parts.size != 3) return@mapNotNull null
                        val propId = parts[1].toIntOrNull() ?: return@mapNotNull null
                        val areaId = parts[2].toIntOrNull() ?: return@mapNotNull null
                        Triple(option.key, propId, areaId)
                    }
                    latestCarPushValues.clear()
                    registerLogCarCallbacksLocked()
                    liveSeriesBuffers.clear()
                    chosen.forEach { liveSeriesBuffers[it.key] = mutableListOf() }
                    recordingStartMs = System.currentTimeMillis()
                    lastUiPublishMs = 0L
                    lastFlushMs = recordingStartMs
                    targetDurationMs = durationMinutes * 60_000L
                    samplingIntervalMs = optimalIntervalMs
                    sampleCount = 0
                    isRecording = true
                    val hz = 1000.0 / optimalIntervalMs
                    statusMessage = "Aufnahme gestartet: $fileName (${optimalIntervalMs} ms / %.1f Hz)".format(hz)
                } catch (e: Exception) {
                    statusMessage = "Fehler beim Erstellen der Log-Datei: ${e.message}"
                    publishStateLocked()
                    return@execute
                }
            }

            publishState()
            val intervalToUse = synchronized(stateLock) { samplingIntervalMs }
            recordingFuture = scheduler.scheduleWithFixedDelay(
                { captureSample() },
                0,
                intervalToUse,
                TimeUnit.MILLISECONDS
            )
        }
    }

    fun stopRecording() {
        scheduler.execute {
            finishRecordingInternal(completedByTimer = false)
        }
    }

    fun openLogForReview(file: File) {
        scheduler.execute {
            val review = readLogReview(file)
            synchronized(stateLock) {
                activeReview = review
            }
            publishState()
        }
    }

    fun closeReview() {
        synchronized(stateLock) {
            activeReview = null
        }
        publishState()
    }

    fun deleteLog(file: File) {
        scheduler.execute {
            try {
                if (file.exists()) {
                    file.delete()
                }
            } catch (_: Exception) {
            }
            synchronized(stateLock) {
                if (activeReview?.file == file) {
                    activeReview = null
                }
            }
            refreshSavedLogsInternal()
            publishState()
        }
    }

    private fun captureSample() {
        val nowMs = System.currentTimeMillis()
        val snapshotSensors: List<LogSensorOption>
        val elapsedMs: Long
        val reachedLimit: Boolean

        synchronized(stateLock) {
            if (!isRecording) return
            snapshotSensors = recordingSensors
            elapsedMs = (nowMs - recordingStartMs).coerceAtLeast(0L)
            reachedLimit = elapsedMs >= targetDurationMs
        }

        val values = readSensorValuesMap(snapshotSensors)
        val elapsedSec = elapsedMs / 1000.0
        val row = mutableListOf(
            LocalDateTime.now().format(rowTimeFormatter),
            "%.2f".format(elapsedSec)
        )
        for (sensor in snapshotSensors) {
            row.add(escapeCsv(values[sensor.key] ?: ""))
        }

        val shouldPublish: Boolean
        synchronized(stateLock) {
            if (!isRecording) return
            for (sensor in snapshotSensors) {
                val numeric = parseNumericValue(values[sensor.key] ?: "")
                if (numeric != null) {
                    val buf = liveSeriesBuffers[sensor.key]
                    if (buf != null) {
                        buf.add(LogChartPoint(elapsedSec, numeric))
                        if (buf.size > MAX_LIVE_CHART_POINTS) {
                            // Thin buffer by 2x to keep live chart fast and bounded in RAM
                            val thinned = ArrayList<LogChartPoint>(buf.size / 2 + 1)
                            var idx = 0
                            while (idx < buf.size) {
                                thinned.add(buf[idx])
                                idx += 2
                            }
                            if (thinned.lastOrNull() != buf.last()) {
                                thinned.add(buf.last())
                            }
                            buf.clear()
                            buf.addAll(thinned)
                        }
                    }
                }
            }
            try {
                activeWriter?.write(row.joinToString(","))
                activeWriter?.newLine()
                if (nowMs - lastFlushMs >= DISK_FLUSH_INTERVAL_MS) {
                    activeWriter?.flush()
                    lastFlushMs = nowMs
                }
                sampleCount += 1
            } catch (e: Exception) {
                statusMessage = "Schreibfehler: ${e.message}"
            }
            shouldPublish = (nowMs - lastUiPublishMs) >= UI_PUBLISH_INTERVAL_MS
            if (shouldPublish) {
                lastUiPublishMs = nowMs
            }
        }

        if (reachedLimit) {
            finishRecordingInternal(completedByTimer = true)
        } else if (shouldPublish) {
            publishState()
        }
    }

    private fun finishRecordingInternal(completedByTimer: Boolean) {
        val finishedFile: File?
        val recordedSamples: Int

        synchronized(stateLock) {
            if (!isRecording) return
            isRecording = false
            recordingFuture?.cancel(false)
            recordingFuture = null
            unregisterLogCarCallbacksLocked()
            try {
                activeWriter?.flush()
                activeWriter?.close()
            } catch (_: Exception) {
            } finally {
                activeWriter = null
            }
            finishedFile = activeLogFile
            recordedSamples = sampleCount
            activeLogFile = null
            statusMessage = if (completedByTimer) {
                "Aufnahme abgeschlossen ($recordedSamples Samples gespeichert)."
            } else {
                "Aufnahme gestoppt ($recordedSamples Samples gespeichert)."
            }
        }

        refreshSavedLogsInternal()
        if (finishedFile != null && finishedFile.exists()) {
            val review = readLogReview(finishedFile)
            synchronized(stateLock) {
                activeReview = review
            }
        }
        publishState()
    }

    private fun refreshAvailableSensorsInternal() {
        val disabledKeys = appContext?.let { AppPreferences.getDisabledDetailSensors(it) } ?: emptySet()
        val freqClasses = appContext?.let { AppPreferences.getAllFrequencyClasses(it) } ?: emptyMap()
        val options = mutableListOf<LogSensorOption>()

        car?.getReadableProperties(disabledKeys)?.forEach { prop ->
            val key = "car:${prop.propertyId}:${prop.areaId}"
            val areaSuffix = if (prop.areaId != 0) " [0x${prop.areaId.toString(16)}]" else ""
            options.add(
                LogSensorOption(
                    key = key,
                    label = "${prop.name}$areaSuffix",
                    category = "CarPropertyManager",
                    isActive = key !in disabledKeys,
                    frequencyClass = freqClasses[key] ?: SensorFrequencyClass.UNKNOWN,
                )
            )
        }

        if (gps != null) {
            options.add(LogSensorOption("gps:lat", "GPS Latitude", "GPS", isActive = "gps:pos" !in disabledKeys, frequencyClass = freqClasses["gps:pos"] ?: SensorFrequencyClass.UNKNOWN))
            options.add(LogSensorOption("gps:lon", "GPS Longitude", "GPS", isActive = "gps:pos" !in disabledKeys, frequencyClass = freqClasses["gps:pos"] ?: SensorFrequencyClass.UNKNOWN))
            options.add(LogSensorOption("gps:alt", "GPS Höhe (m)", "GPS", isActive = "gps:alt" !in disabledKeys, frequencyClass = freqClasses["gps:alt"] ?: SensorFrequencyClass.UNKNOWN))
            options.add(LogSensorOption("gps:spd", "GPS Geschwindigkeit (km/h)", "GPS", isActive = "gps:spd" !in disabledKeys, frequencyClass = freqClasses["gps:spd"] ?: SensorFrequencyClass.UNKNOWN))
        }

        sensors?.getStructuredReadableSensors()?.forEach { hw ->
            val key = "hw:${hw.type}:${hw.name}"
            options.add(
                LogSensorOption(
                    key = key,
                    label = hw.name,
                    category = "Hardware",
                    isActive = key !in disabledKeys,
                    frequencyClass = freqClasses[key] ?: SensorFrequencyClass.UNKNOWN,
                )
            )
        }

        synchronized(stateLock) {
            availableSensors = options
            // Clean up any stale selected keys no longer present
            val validKeys = options.map { it.key }.toSet()
            selectedKeys.retainAll(validKeys)
        }
    }

    private fun registerLogCarCallbacksLocked() {
        unregisterLogCarCallbacksLocked()
        if (selectedCarTargets.isEmpty()) return
        val manager = car?.getPropertyManagerOrNull() ?: return
        activeCarManager = manager

        val configsById = try {
            manager.propertyList.associateBy { it.propertyId }
        } catch (_: Exception) {
            emptyMap()
        }

        val uniquePropIds = selectedCarTargets.map { it.second }.distinct()
        var anyRegistered = false
        for (propId in uniquePropIds) {
            val cfg = configsById[propId]
            val rate = if (cfg != null && cfg.changeMode == CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS) {
                val maxRate = cfg.maxSampleRate
                if (maxRate > 0f) min(maxRate, MAX_CAR_CALLBACK_HZ) else CarPropertyManager.SENSOR_RATE_FASTEST
            } else {
                CarPropertyManager.SENSOR_RATE_ONCHANGE
            }
            try {
                if (manager.registerCallback(logCarCallback, propId, rate)) {
                    anyRegistered = true
                }
            } catch (_: Exception) {
            }
        }
        logCarCallbackRegistered = anyRegistered
    }

    private fun unregisterLogCarCallbacksLocked() {
        if (logCarCallbackRegistered) {
            try {
                activeCarManager?.unregisterCallback(logCarCallback)
            } catch (_: Exception) {
            }
            logCarCallbackRegistered = false
        }
        activeCarManager = null
    }

    private fun readSensorValuesMap(requested: List<LogSensorOption>): Map<String, String> {
        val result = HashMap<String, String>(requested.size)
        val requestedKeys = requested.map { it.key }.toSet()

        val carTargets = synchronized(stateLock) { selectedCarTargets }
        if (carTargets.isNotEmpty()) {
            val currentCar = car
            val manager = currentCar?.getPropertyManagerOrNull()
            for ((key, propId, areaId) in carTargets) {
                val pushed = latestCarPushValues[key]
                if (pushed != null) {
                    result[key] = pushed
                } else if (manager != null) {
                    try {
                        val pv = manager.getProperty<Any>(propId, areaId)
                        if (pv != null && pv.value != null) {
                            val formatted = currentCar.formatPropertyValue(pv.value)
                            latestCarPushValues[key] = formatted
                            result[key] = formatted
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val currentGps = gps
        if (currentGps != null) {
            if ("gps:lat" in requestedKeys) result["gps:lat"] = "%.6f".format(currentGps.latitude)
            if ("gps:lon" in requestedKeys) result["gps:lon"] = "%.6f".format(currentGps.longitude)
            if ("gps:alt" in requestedKeys) result["gps:alt"] = "%.1f".format(currentGps.altitude)
            if ("gps:spd" in requestedKeys) result["gps:spd"] = "%.2f".format(currentGps.speed * 3.6f)
        }

        if (requestedKeys.any { it.startsWith("hw:") }) {
            val currentSensors = sensors
            if (currentSensors != null) {
                for (hw in currentSensors.getStructuredReadableSensors()) {
                    val key = "hw:${hw.type}:${hw.name}"
                    if (key in requestedKeys) {
                        result[key] = hw.value
                    }
                }
            }
        }

        return result
    }

    private fun refreshSavedLogsInternal() {
        val ctx = appContext ?: return
        val dir = getLogsDir(ctx)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

        val entries = files.map { file ->
            val lineCount = try {
                file.useLines { seq -> seq.count() }
            } catch (_: Exception) {
                0
            }
            val samples = (lineCount - 1).coerceAtLeast(0)
            val created = Instant.ofEpochMilli(file.lastModified())
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
                .format(displayTimestampFormatter)
            SavedLogEntry(
                fileName = file.name,
                file = file,
                sampleCount = samples,
                sizeBytes = file.length(),
                createdLabel = created,
            )
        }

        synchronized(stateLock) {
            savedLogs = entries
        }
    }

    private fun readLogReview(file: File): LogReviewData? {
        if (!file.exists()) return null
        return try {
            val lines = file.readLines()
            val preview = if (lines.size > MAX_PREVIEW_LINES) {
                lines.take(MAX_PREVIEW_LINES).joinToString("\n") +
                    "\n... (${lines.size - MAX_PREVIEW_LINES} weitere Zeilen)"
            } else {
                lines.joinToString("\n")
            }
            val parsedSeries = parseCsvSeries(lines)
            LogReviewData(
                fileName = file.name,
                totalLines = (lines.size - 1).coerceAtLeast(0),
                previewText = preview,
                file = file,
                series = parsedSeries,
            )
        } catch (e: Exception) {
            LogReviewData(
                fileName = file.name,
                totalLines = 0,
                previewText = "Fehler beim Lesen: ${e.message}",
                file = file,
                series = emptyList(),
            )
        }
    }

    private fun parseCsvSeries(lines: List<String>): List<LogChartSeries> {
        if (lines.size < 2) return emptyList()
        val header = parseCsvRow(lines.first())
        if (header.size < 3) return emptyList()

        val sensorLabels = header.drop(2)
        val buffers = sensorLabels.map { mutableListOf<LogChartPoint>() }

        for (i in 1 until lines.size) {
            val cols = parseCsvRow(lines[i])
            if (cols.size < 3) continue
            val elapsedSec = cols[1].replace(',', '.').toDoubleOrNull() ?: (i - 1).toDouble()
            for (sIdx in sensorLabels.indices) {
                val colIdx = sIdx + 2
                if (colIdx >= cols.size) continue
                val num = parseNumericValue(cols[colIdx])
                if (num != null) {
                    buffers[sIdx].add(LogChartPoint(elapsedSec, num))
                }
            }
        }

        return sensorLabels.mapIndexed { idx, label ->
            LogChartSeries(label = label, points = buffers[idx])
        }
    }

    private fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        result.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(ch)
                }
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private fun parseNumericValue(raw: String): Double? {
        val trimmed = raw.trim().lowercase()
        if (trimmed == "true") return 1.0
        if (trimmed == "false") return 0.0
        val match = NUMBER_REGEX.find(raw) ?: return null
        return match.value.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun getLogsDir(context: Context): File {
        val dir = File(context.filesDir, "logs")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun escapeCsv(raw: String): String {
        return if (raw.contains(",") || raw.contains("\"") || raw.contains("\n")) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else {
            raw
        }
    }

    private fun publishState() {
        synchronized(stateLock) {
            publishStateLocked()
        }
    }

    private fun publishStateLocked() {
        val elapsed = if (isRecording) {
            (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val liveSeriesSnapshot = if (isRecording) {
            recordingSensors.map { sensor ->
                LogChartSeries(
                    label = sensor.label,
                    points = liveSeriesBuffers[sensor.key]?.toList().orEmpty(),
                )
            }
        } else {
            emptyList()
        }
        _uiState.postValue(
            LogUiState(
                availableSensors = availableSensors,
                selectedSensorKeys = HashSet(selectedKeys),
                durationMinutes = durationMinutes,
                isRecording = isRecording,
                elapsedMs = elapsed,
                targetDurationMs = targetDurationMs,
                samplingIntervalMs = samplingIntervalMs,
                sampleCount = sampleCount,
                statusMessage = statusMessage,
                liveSeries = liveSeriesSnapshot,
                savedLogs = savedLogs,
                activeReview = activeReview,
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        if (isRecording) {
            finishRecordingInternal(completedByTimer = false)
        }
        scheduler.shutdownNow()
    }
}
