package de.kernrot.carstats.ui.details

import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import android.hardware.Sensor
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.AppPreferences
import de.kernrot.carstats.SensorFrequencyClass
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.ReadableCarProperty
import de.kernrot.carstats.automotive.ReadableHardwareSensor
import de.kernrot.carstats.automotive.SensorUpdateSample
import de.kernrot.carstats.automotive.SensorWrapper
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

enum class DetailsSortMode {
    GROUPED,
    FASTEST_FIRST,
}

data class DetailItem(
    val key: String,
    val label: String,
    val value: String,
    val meta: String = "",
    val greenIntensity: Float = 0f,
    val effectiveIntervalMs: Double? = null,
    val disabled: Boolean = false,
    val history: List<SensorUpdateSample> = emptyList(),
)

data class DetailGroup(
    val title: String,
    val subtitle: String,
    val items: List<DetailItem>,
)

data class DetailsUiState(
    val timestamp: String,
    val totalCount: Int,
    val sortMode: DetailsSortMode = DetailsSortMode.GROUPED,
    val groups: List<DetailGroup>,
)

private data class SensorChangeTracker(
    var lastValue: String,
    var lastChangeMs: Long,
    var avgIntervalMs: Double? = null,
    var unchangedPolls: Int = 0,
    var pollIntervalMs: Long = 1_000L,
    var nextPollMs: Long = 0L,
    var probeBurstRemaining: Int = 0,
    var lastProbeMs: Long = 0L,
    val history: ArrayDeque<SensorUpdateSample> = ArrayDeque(),
)

class DetailsViewModel : ViewModel() {

    companion object {
        private const val DECA_SECOND_INTERVAL_MS = 10_000L
        private const val MIN_SENSOR_INTERVAL_SEC = 0.01
        private const val DEAD_SENSOR_TIMEOUT_MS = 36_000_000L // 10 hours (36,000 s)
        private const val TICK_INTERVAL_MS = 100L // 10 Hz sub-second acquisition tick
        private const val UI_PUBLISH_INTERVAL_MS = 500L // 2 Hz UI refresh to stay smooth
        private const val MIN_POLL_INTERVAL_MS = 100L
        private const val INITIAL_POLL_INTERVAL_MS = 250L
        private const val MAX_POLL_INTERVAL_MS = 1_800_000L // cap backoff polling at 30 min
        private const val PROBE_PERIOD_MS = 60_000L // periodically probe slower sensors for faster updates
        private const val PROBE_BURST_READS = 3 // consecutive fast reads per probe burst
        private const val MAX_CONTINUOUS_CALLBACK_HZ = 20f // up to 50 ms push rate
        private const val MIN_HISTORY_SAMPLES = 10
        private const val MIN_HISTORY_WINDOW_MS = 10_000L // at least last 10 seconds
        private const val MAX_HISTORY_SAMPLES = 500
        private val NUMBER_REGEX = Regex("[-+]?\\d+(?:\\.\\d+)?")
    }

    private val _uiState = MutableLiveData(
        DetailsUiState(
            timestamp = "--:--:--",
            totalCount = 0,
            groups = emptyList(),
        )
    )
    val uiState: LiveData<DetailsUiState> = _uiState

    private val _gyroUiState = MutableLiveData(
        DetailsUiState(
            timestamp = "--:--:--",
            totalCount = 0,
            groups = emptyList(),
        )
    )
    val gyroUiState: LiveData<DetailsUiState> = _gyroUiState

    @Volatile
    private var gyroViewActive: Boolean = false

    private val appStartMs: Long = System.currentTimeMillis()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val trackers = ConcurrentHashMap<String, SensorChangeTracker>()
    private val disabledKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val enabledGyroKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val autoDisabledKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val frozenValues = ConcurrentHashMap<String, String>()
    private val fastestIntervalsMs = ConcurrentHashMap<String, Long>()
    private val frequencyClasses = ConcurrentHashMap<String, SensorFrequencyClass>()
    private val eventDrivenCarKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var lastUiPublishMs: Long = 0L

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var car: CarWrapper? = null

    @Volatile
    private var propertyManager: CarPropertyManager? = null

    @Volatile
    private var carCallbacksRegistered: Boolean = false

    @Volatile
    private var sensors: SensorWrapper? = null

    @Volatile
    private var gps: GpsWrapper? = null

    @Volatile
    private var sortMode: DetailsSortMode = DetailsSortMode.GROUPED

    private val carPropertyCallback = object : CarPropertyManager.CarPropertyEventCallback {
        override fun onChangeEvent(value: CarPropertyValue<*>) {
            if (value.status != CarPropertyValue.STATUS_AVAILABLE || value.value == null) return
            val key = "car:${value.propertyId}:${value.areaId}"
            if (key in disabledKeys) return
            val formatted = car?.formatPropertyValue(value.value) ?: value.value.toString()
            eventDrivenCarKeys.add(key)
            observeValue(key, formatted, System.currentTimeMillis(), allowAutoDisable = true)
        }

        override fun onErrorEvent(propId: Int, zone: Int) = Unit
    }

    init {
        val decaHistory = ArrayDeque<SensorUpdateSample>().apply {
            addLast(SensorUpdateSample(appStartMs, "0", 0.0))
        }
        trackers["ref:deca-second"] = SensorChangeTracker(
            lastValue = "0",
            lastChangeMs = appStartMs,
            avgIntervalMs = DECA_SECOND_INTERVAL_MS.toDouble(),
            pollIntervalMs = INITIAL_POLL_INTERVAL_MS,
            nextPollMs = appStartMs + INITIAL_POLL_INTERVAL_MS,
            history = decaHistory,
        )
        scheduler.scheduleWithFixedDelay(
            { refreshDetails(forcePublish = false) },
            0,
            TICK_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )
    }

    fun initPreferences(context: Context) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
            disabledKeys.clear()
            disabledKeys.addAll(AppPreferences.getDisabledDetailSensors(ctx))
            fastestIntervalsMs.clear()
            fastestIntervalsMs.putAll(AppPreferences.getAllFastestIntervals(ctx))
            frequencyClasses.clear()
            frequencyClasses.putAll(AppPreferences.getAllFrequencyClasses(ctx))
            scheduler.execute { refreshDetails(forcePublish = true) }
        }
    }

    fun emitCar(car: CarWrapper) {
        this.car = car
        scheduler.execute {
            registerCarPropertyCallbacks(car)
            refreshDetails(forcePublish = true)
        }
    }

    fun refreshAfterPermissions() {
        val currentCar = car ?: return
        scheduler.execute {
            unregisterCarCallbacks()
            registerCarPropertyCallbacks(currentCar)
            refreshDetails(forcePublish = true)
        }
    }

    private fun registerCarPropertyCallbacks(car: CarWrapper) {
        val manager = car.getPropertyManagerOrNull() ?: return
        if (carCallbacksRegistered && propertyManager === manager) return
        unregisterCarCallbacks()
        propertyManager = manager

        val configs = car.getAllAvailablePropertyConfigs()

        var anyRegistered = false
        for (config in configs) {
            val rate = if (config.changeMode == CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS) {
                val maxRate = config.maxSampleRate
                if (maxRate > 0f) min(maxRate, MAX_CONTINUOUS_CALLBACK_HZ) else CarPropertyManager.SENSOR_RATE_FAST
            } else {
                CarPropertyManager.SENSOR_RATE_ONCHANGE
            }

            try {
                if (manager.registerCallback(carPropertyCallback, config.propertyId, rate)) {
                    anyRegistered = true
                }
            } catch (_: Exception) {
                // Skip properties that cannot be subscribed
            }
        }
        carCallbacksRegistered = anyRegistered
    }

    private fun unregisterCarCallbacks() {
        if (carCallbacksRegistered) {
            try {
                propertyManager?.unregisterCallback(carPropertyCallback)
            } catch (_: Exception) {
            }
            carCallbacksRegistered = false
        }
    }

    fun emitSensors(sensors: SensorWrapper) {
        this.sensors = sensors
        scheduler.execute { refreshDetails(forcePublish = true) }
    }

    fun emitGps(gps: GpsWrapper) {
        this.gps = gps
        scheduler.execute { refreshDetails(forcePublish = true) }
    }

    fun toggleSortMode() {
        sortMode = when (sortMode) {
            DetailsSortMode.GROUPED -> DetailsSortMode.FASTEST_FIRST
            DetailsSortMode.FASTEST_FIRST -> DetailsSortMode.GROUPED
        }
        scheduler.execute { refreshDetails(forcePublish = true) }
    }

    fun setGyroViewActive(active: Boolean) {
        gyroViewActive = active
        sensors?.setGyroViewActive(active)
        if (active) {
            scheduler.execute { refreshDetails(forcePublish = true) }
        }
    }

    fun toggleSensorEnabled(key: String) {
        if (key.startsWith("gyro:")) {
            val nowEnabled = if (key in enabledGyroKeys) {
                enabledGyroKeys.remove(key)
                false
            } else {
                enabledGyroKeys.add(key)
                frozenValues.remove(key)
                true
            }
            sensors?.setGyroSensorEnabled(key, nowEnabled)
            scheduler.execute { refreshDetails(forcePublish = true) }
            return
        }

        if (key in disabledKeys) {
            disabledKeys.remove(key)
            autoDisabledKeys.remove(key)
            frozenValues.remove(key)
            val nowMs = System.currentTimeMillis()
            val bestPoll = getBestPollIntervalMs(key)
            trackers[key]?.let { tracker ->
                tracker.lastChangeMs = nowMs
                tracker.unchangedPolls = 0
                tracker.pollIntervalMs = bestPoll
                tracker.nextPollMs = 0L
            }
        } else {
            disabledKeys.add(key)
            autoDisabledKeys.remove(key)
            trackers[key]?.lastValue?.let { frozenValues[key] = it }
        }
        persistDisabledKeys()
        scheduler.execute { refreshDetails(forcePublish = true) }
    }

    private fun autoDisableSensor(key: String, lastValue: String) {
        disabledKeys.add(key)
        autoDisabledKeys.add(key)
        frozenValues[key] = lastValue
        persistDisabledKeys()
    }

    private fun persistDisabledKeys() {
        appContext?.let { ctx ->
            AppPreferences.setDisabledDetailSensors(ctx, disabledKeys)
        }
    }

    private fun getBestPollIntervalMs(key: String): Long {
        val ratedClass = frequencyClasses[key]
        val classInterval = if (ratedClass != null && ratedClass != SensorFrequencyClass.UNKNOWN) {
            ratedClass.intervalMs
        } else {
            null
        }
        val saved = fastestIntervalsMs[key]
        val best = when {
            classInterval != null && saved != null -> min(classInterval, saved)
            classInterval != null -> classInterval
            saved != null -> saved
            else -> INITIAL_POLL_INTERVAL_MS
        }
        return best.coerceIn(MIN_POLL_INTERVAL_MS, MAX_POLL_INTERVAL_MS)
    }

    private fun updateFrequencyRating(key: String, intervalMs: Double?) {
        val candidate = SensorFrequencyClass.fromIntervalMs(intervalMs)
        if (candidate == SensorFrequencyClass.UNKNOWN) return
        val previous = frequencyClasses[key]
        if (candidate.isFasterThan(previous)) {
            frequencyClasses[key] = candidate
            appContext?.let { ctx ->
                AppPreferences.setFrequencyClass(ctx, key, candidate)
            }
        }
    }

    private fun recordFastestInterval(key: String, deltaMs: Long) {
        if (deltaMs < 10L) return
        val current = fastestIntervalsMs[key]
        if (current == null || deltaMs < current) {
            fastestIntervalsMs[key] = deltaMs
            appContext?.let { ctx ->
                AppPreferences.recordFastestIntervalMs(ctx, key, deltaMs)
            }
        }
        updateFrequencyRating(key, deltaMs.toDouble())
    }

    private fun refreshDetails(forcePublish: Boolean = false) {
        val nowMs = System.currentTimeMillis()
        val disabledSnapshot = HashSet(disabledKeys)

        // Trigger periodic fast-probe bursts on sensors below the highest tier (0.01 s) to check if faster values appear
        for ((key, tracker) in trackers) {
            if (key in disabledSnapshot || key in eventDrivenCarKeys || key == "ref:deca-second") continue
            val freqClass = frequencyClasses[key] ?: SensorFrequencyClass.UNKNOWN
            if (freqClass != SensorFrequencyClass.F_0_01S &&
                tracker.probeBurstRemaining == 0 &&
                nowMs - tracker.lastProbeMs >= PROBE_PERIOD_MS
            ) {
                tracker.probeBurstRemaining = PROBE_BURST_READS
                tracker.lastProbeMs = nowMs
                tracker.nextPollMs = nowMs // probe immediately
            }
        }

        val notDueKeys = trackers.entries
            .filter { (key, tracker) ->
                key !in disabledSnapshot && (nowMs < tracker.nextPollMs || key in eventDrivenCarKeys)
            }
            .map { it.key }
            .toSet()

        val shouldPublishUi = forcePublish || (nowMs - lastUiPublishMs >= UI_PUBLISH_INTERVAL_MS)
        if (!shouldPublishUi) {
            // Fast background acquisition pass only for due polled sensors (no UI rebuild overhead)
            pollDueSensorsLightweight(nowMs, disabledSnapshot, notDueKeys)
            return
        }
        lastUiPublishMs = nowMs
        val groups = mutableListOf<DetailGroup>()

        // 1. Reference fake sensor "deca-second" on top (updates every 10s -> medium green)
        val decaKey = "ref:deca-second"
        val decaDisabled = decaKey in disabledSnapshot
        val decaItem = if (decaDisabled) {
            DetailItem(
                key = decaKey,
                label = "deca-second",
                value = frozenValues[decaKey] ?: "pausiert",
                meta = "App-intern · Deaktiviert",
                greenIntensity = 0f,
                effectiveIntervalMs = null,
                disabled = true,
            )
        } else {
            val decaCount = ((nowMs - appStartMs) / DECA_SECOND_INTERVAL_MS).coerceAtLeast(0L)
            val decaValue = decaCount.toString()
            val decaIntervalMs = observeValue(decaKey, decaValue, nowMs, allowAutoDisable = false)
                ?: DECA_SECOND_INTERVAL_MS.toDouble()
            DetailItem(
                key = decaKey,
                label = "deca-second",
                value = decaValue,
                meta = "App-intern · Intervall ${formatInterval(decaIntervalMs)}",
                greenIntensity = computeGreenIntensity(decaIntervalMs),
                effectiveIntervalMs = decaIntervalMs,
                disabled = false,
                history = getHistorySnapshot(decaKey),
            )
        }
        groups.add(
            DetailGroup(
                title = "Referenz",
                subtitle = "Mittelgrün = 10 s",
                items = listOf(decaItem),
            )
        )

        // 2. Vehicle properties (skip VHAL read for disabled and not-yet-due keys)
        val currentCar = car
        if (currentCar != null) {
            val skipReadKeys = disabledSnapshot + notDueKeys
            val readableProperties = currentCar.getReadableProperties(skipReadKeys)
            val groupedCar = linkedMapOf<String, MutableList<DetailItem>>()
            val carGroupOrder = listOf(
                "Fahrt und Antrieb",
                "Energie und Batterie",
                "Klima, Innenraum und Karosserie",
                "Fahrzeuginfo",
                "System und Anzeige",
                "Weitere Fahrzeug-Werte",
            )
            carGroupOrder.forEach { groupedCar[it] = mutableListOf() }

            for (prop in readableProperties) {
                val key = "car:${prop.propertyId}:${prop.areaId}"
                val category = classifyCarProperty(prop)
                val areaSuffix = if (prop.areaId != 0) "Area 0x${prop.areaId.toString(16)}" else ""

                val item = if (key in disabledSnapshot) {
                    val disabledLabel = if (key in autoDisabledKeys) "Auto-deaktiviert (>10 h)" else "Deaktiviert"
                    val meta = listOf("CarPropertyManager", prop.typeName, areaSuffix, disabledLabel)
                        .filter { it.isNotEmpty() }
                        .joinToString(" · ")
                    DetailItem(
                        key = key,
                        label = prop.name,
                        value = frozenValues[key] ?: "pausiert",
                        meta = meta,
                        greenIntensity = 0f,
                        effectiveIntervalMs = null,
                        disabled = true,
                    )
                } else {
                    val wasPolled = key !in notDueKeys
                    val displayValue = if (wasPolled) prop.value else (trackers[key]?.lastValue ?: prop.value)
                    val effectiveIntervalMs = if (wasPolled) {
                        observeValue(key, displayValue, nowMs, allowAutoDisable = true)
                    } else {
                        currentEffectiveInterval(key, nowMs)
                    }

                    if (key in disabledKeys) {
                        val meta = listOf("CarPropertyManager", prop.typeName, areaSuffix, "Auto-deaktiviert (>10 h)")
                            .filter { it.isNotEmpty() }
                            .joinToString(" · ")
                        DetailItem(
                            key = key,
                            label = prop.name,
                            value = frozenValues[key] ?: displayValue,
                            meta = meta,
                            greenIntensity = 0f,
                            effectiveIntervalMs = null,
                            disabled = true,
                        )
                    } else {
                        val intervalSuffix = formatStatusMeta(key, effectiveIntervalMs)
                        val meta = listOf("CarPropertyManager", prop.typeName, areaSuffix, intervalSuffix)
                            .filter { it.isNotEmpty() }
                            .joinToString(" · ")
                        DetailItem(
                            key = key,
                            label = prop.name,
                            value = displayValue,
                            meta = meta,
                            greenIntensity = computeGreenIntensity(effectiveIntervalMs),
                            effectiveIntervalMs = effectiveIntervalMs,
                            disabled = false,
                            history = getHistorySnapshot(key),
                        )
                    }
                }

                groupedCar.getOrPut(category) { mutableListOf() }.add(item)
            }

            for ((title, items) in groupedCar) {
                if (items.isNotEmpty()) {
                    groups.add(
                        DetailGroup(
                            title = title,
                            subtitle = "${items.size} Werte",
                            items = items,
                        )
                    )
                }
            }
        }

        // 3. GPS
        val currentGps = gps
        if (currentGps != null) {
            val posVal = "%.6f, %.6f".format(currentGps.latitude, currentGps.longitude)
            val altVal = "%.1f m".format(currentGps.altitude)
            val spdVal = "%.2f m/s (%.1f km/h)".format(currentGps.speed, currentGps.speed * 3.6f)
            val timeVal = currentGps.time.format(timeFormatter)

            val gpsItems = listOf(
                buildTrackedItem(
                    key = "gps:pos",
                    label = "Position",
                    liveValue = posVal,
                    prefixMeta = "±%.1f m".format(currentGps.locationAccuracy),
                    nowMs = nowMs,
                    disabledSnapshot = disabledSnapshot,
                    notDueKeys = notDueKeys,
                ),
                buildTrackedItem(
                    key = "gps:alt",
                    label = "Höhe",
                    liveValue = altVal,
                    prefixMeta = "",
                    nowMs = nowMs,
                    disabledSnapshot = disabledSnapshot,
                    notDueKeys = notDueKeys,
                ),
                buildTrackedItem(
                    key = "gps:spd",
                    label = "Geschwindigkeit",
                    liveValue = spdVal,
                    prefixMeta = "±%.2f m/s".format(currentGps.speedAccuracy),
                    nowMs = nowMs,
                    disabledSnapshot = disabledSnapshot,
                    notDueKeys = notDueKeys,
                ),
                buildTrackedItem(
                    key = "gps:time",
                    label = "Letztes GPS-Signal",
                    liveValue = timeVal,
                    prefixMeta = "",
                    nowMs = nowMs,
                    disabledSnapshot = disabledSnapshot,
                    notDueKeys = notDueKeys,
                ),
            )

            groups.add(
                DetailGroup(
                    title = "GPS und Standort",
                    subtitle = "${gpsItems.size} Werte",
                    items = gpsItems,
                )
            )
        }

        // 4. Hardware sensors
        val currentSensors = sensors
        if (currentSensors != null) {
            val activeSensors = currentSensors.getStructuredReadableSensors()
            val groupedSensors = linkedMapOf<String, MutableList<DetailItem>>()
            val sensorGroupOrder = listOf(
                "Bewegungssensoren",
                "Position und Orientierung",
                "Umgebungssensoren",
                "Weitere Hardware-Sensoren",
            )
            sensorGroupOrder.forEach { groupedSensors[it] = mutableListOf() }

            for (sensor in activeSensors) {
                val key = "hw:${sensor.type}:${sensor.name}"
                val category = classifyHardwareSensor(sensor)

                val item = if (key in disabledSnapshot) {
                    val disabledLabel = if (key in autoDisabledKeys) "Auto-deaktiviert (>10 h)" else "Deaktiviert"
                    DetailItem(
                        key = key,
                        label = sensor.name,
                        value = frozenValues[key] ?: "pausiert",
                        meta = "Typ ${sensor.type} · $disabledLabel",
                        greenIntensity = 0f,
                        effectiveIntervalMs = null,
                        disabled = true,
                    )
                } else {
                    val wasPolled = key !in notDueKeys
                    val elapsedHw = (nowMs - sensor.lastChangeMs).coerceAtLeast(0L)
                    val effectiveIntervalMs = if (elapsedHw >= DEAD_SENSOR_TIMEOUT_MS) {
                        autoDisableSensor(key, sensor.value)
                        null
                    } else if (sensor.avgIntervalMs != null) {
                        sensor.fastestIntervalMs?.let { recordFastestInterval(key, it) }
                        val effective = max(sensor.avgIntervalMs, elapsedHw.toDouble())
                        updateFrequencyRating(key, effective)
                        trackers[key] = SensorChangeTracker(
                            lastValue = sensor.value,
                            lastChangeMs = sensor.lastChangeMs,
                            avgIntervalMs = sensor.avgIntervalMs,
                            unchangedPolls = 0,
                            pollIntervalMs = getBestPollIntervalMs(key),
                            nextPollMs = nowMs + getBestPollIntervalMs(key),
                        )
                        effective
                    } else if (wasPolled) {
                        observeValue(key, sensor.value, nowMs, allowAutoDisable = true)
                    } else {
                        currentEffectiveInterval(key, nowMs)
                    }

                    if (key in disabledKeys) {
                        DetailItem(
                            key = key,
                            label = sensor.name,
                            value = frozenValues[key] ?: sensor.value,
                            meta = "Typ ${sensor.type} · Auto-deaktiviert (>10 h)",
                            greenIntensity = 0f,
                            effectiveIntervalMs = null,
                            disabled = true,
                        )
                    } else {
                        val intervalSuffix = formatStatusMeta(key, effectiveIntervalMs)
                        val hwHistory = if (sensor.history.isNotEmpty()) sensor.history else getHistorySnapshot(key)
                        DetailItem(
                            key = key,
                            label = sensor.name,
                            value = sensor.value,
                            meta = "Typ ${sensor.type} · $intervalSuffix",
                            greenIntensity = computeGreenIntensity(effectiveIntervalMs),
                            effectiveIntervalMs = effectiveIntervalMs,
                            disabled = false,
                            history = hwHistory,
                        )
                    }
                }

                groupedSensors.getOrPut(category) { mutableListOf() }.add(item)
            }

            for ((title, items) in groupedSensors) {
                if (items.isNotEmpty()) {
                    groups.add(
                        DetailGroup(
                            title = title,
                            subtitle = "${items.size} aktiv",
                            items = items,
                        )
                    )
                }
            }
        }

        val currentSortMode = sortMode
        val finalGroups = when (currentSortMode) {
            DetailsSortMode.GROUPED -> groups
            DetailsSortMode.FASTEST_FIRST -> {
                val allSorted = groups
                    .flatMap { group ->
                        group.items.map { item ->
                            val prefixedMeta = if (group.title == "Referenz") {
                                "Referenz · ${item.meta}"
                            } else {
                                "${group.title} · ${item.meta}"
                            }
                            item.copy(meta = prefixedMeta)
                        }
                    }
                    .sortedWith(
                        compareBy<DetailItem> { it.disabled }
                            .thenBy { it.effectiveIntervalMs ?: Double.MAX_VALUE }
                            .thenBy { it.label }
                    )
                listOf(
                    DetailGroup(
                        title = "Schnellste Updates zuerst",
                        subtitle = "${allSorted.size} Werte",
                        items = allSorted,
                    )
                )
            }
        }

        val totalCount = finalGroups.sumOf { it.items.size }
        _uiState.postValue(
            DetailsUiState(
                timestamp = LocalDateTime.now().format(timeFormatter),
                totalCount = totalCount,
                sortMode = currentSortMode,
                groups = finalGroups,
            )
        )

        if (gyroViewActive) {
            publishGyroState(nowMs, disabledSnapshot)
        }
    }

    private fun publishGyroState(nowMs: Long, disabledSnapshot: Set<String>) {
        val currentSensors = sensors
        val gyroItems = mutableListOf<DetailItem>()
        if (currentSensors != null) {
            for (sensor in currentSensors.getGyroReadableSensors()) {
                val key = "gyro:${sensor.type}:${sensor.name}"
                val isEnabled = key in enabledGyroKeys
                if (!isEnabled) {
                    gyroItems.add(
                        DetailItem(
                            key = key,
                            label = "[GYRO] ${sensor.name}",
                            value = frozenValues[key] ?: "pausiert",
                            meta = "GYRO · Typ ${sensor.type} · Deaktiviert (tippen zum Aktivieren)",
                            greenIntensity = 0f,
                            effectiveIntervalMs = null,
                            disabled = true,
                        )
                    )
                } else {
                    frozenValues[key] = sensor.value
                    sensor.fastestIntervalMs?.let { recordFastestInterval(key, it) }
                    val elapsed = (nowMs - sensor.lastChangeMs).coerceAtLeast(0L).toDouble()
                    val effective = sensor.avgIntervalMs?.let { max(it, elapsed) }
                    if (effective != null) {
                        updateFrequencyRating(key, effective)
                    }
                    val statusMeta = formatStatusMeta(key, effective)
                    gyroItems.add(
                        DetailItem(
                            key = key,
                            label = "[GYRO] ${sensor.name}",
                            value = sensor.value,
                            meta = "GYRO · Typ ${sensor.type} · $statusMeta",
                            greenIntensity = computeGreenIntensity(effective),
                            effectiveIntervalMs = effective,
                            disabled = false,
                            history = sensor.history,
                        )
                    )
                }
            }
        }

        val gyroGroups = if (gyroItems.isEmpty()) {
            emptyList()
        } else {
            listOf(
                DetailGroup(
                    title = "GYRO, ACCEL UND MAGNET (ON-DEMAND)",
                    subtitle = "${gyroItems.size} Sensoren",
                    items = gyroItems,
                )
            )
        }
        _gyroUiState.postValue(
            DetailsUiState(
                timestamp = LocalDateTime.now().format(timeFormatter),
                totalCount = gyroItems.size,
                groups = gyroGroups,
            )
        )
    }

    private fun pollDueSensorsLightweight(
        nowMs: Long,
        disabledSnapshot: Set<String>,
        notDueKeys: Set<String>,
    ) {
        val currentCar = car
        if (currentCar != null) {
            val skipReadKeys = disabledSnapshot + notDueKeys
            val props = currentCar.getReadableProperties(skipReadKeys)
            for (prop in props) {
                val key = "car:${prop.propertyId}:${prop.areaId}"
                if (key !in skipReadKeys) {
                    observeValue(key, prop.value, nowMs, allowAutoDisable = true)
                }
            }
        }

        val currentGps = gps
        if (currentGps != null) {
            if ("gps:pos" !in disabledSnapshot && "gps:pos" !in notDueKeys) {
                observeValue("gps:pos", "%.6f, %.6f".format(currentGps.latitude, currentGps.longitude), nowMs, true)
            }
            if ("gps:alt" !in disabledSnapshot && "gps:alt" !in notDueKeys) {
                observeValue("gps:alt", "%.1f m".format(currentGps.altitude), nowMs, true)
            }
            if ("gps:spd" !in disabledSnapshot && "gps:spd" !in notDueKeys) {
                observeValue("gps:spd", "%.2f m/s (%.1f km/h)".format(currentGps.speed, currentGps.speed * 3.6f), nowMs, true)
            }
        }
    }

    private fun buildTrackedItem(
        key: String,
        label: String,
        liveValue: String,
        prefixMeta: String,
        nowMs: Long,
        disabledSnapshot: Set<String>,
        notDueKeys: Set<String>,
    ): DetailItem {
        if (key in disabledSnapshot) {
            val disabledLabel = if (key in autoDisabledKeys) "Auto-deaktiviert (>10 h)" else "Deaktiviert"
            val meta = listOf(prefixMeta, disabledLabel).filter { it.isNotEmpty() }.joinToString(" · ")
            return DetailItem(
                key = key,
                label = label,
                value = frozenValues[key] ?: "pausiert",
                meta = meta,
                greenIntensity = 0f,
                effectiveIntervalMs = null,
                disabled = true,
            )
        }

        val wasPolled = key !in notDueKeys
        val displayValue = if (wasPolled) liveValue else (trackers[key]?.lastValue ?: liveValue)
        val intervalMs = if (wasPolled) {
            observeValue(key, displayValue, nowMs, allowAutoDisable = true)
        } else {
            currentEffectiveInterval(key, nowMs)
        }

        if (key in disabledKeys) {
            val meta = listOf(prefixMeta, "Auto-deaktiviert (>10 h)").filter { it.isNotEmpty() }.joinToString(" · ")
            return DetailItem(
                key = key,
                label = label,
                value = frozenValues[key] ?: displayValue,
                meta = meta,
                greenIntensity = 0f,
                effectiveIntervalMs = null,
                disabled = true,
            )
        }

        val meta = listOf(prefixMeta, formatStatusMeta(key, intervalMs))
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        return DetailItem(
            key = key,
            label = label,
            value = displayValue,
            meta = meta,
            greenIntensity = computeGreenIntensity(intervalMs),
            effectiveIntervalMs = intervalMs,
            disabled = false,
            history = getHistorySnapshot(key),
        )
    }

    private fun currentEffectiveInterval(key: String, nowMs: Long): Double? {
        val tracker = trackers[key] ?: return null
        val learned = tracker.avgIntervalMs ?: return null
        val elapsedSinceChange = (nowMs - tracker.lastChangeMs).coerceAtLeast(0L).toDouble()
        return max(learned, elapsedSinceChange)
    }

    private fun getHistorySnapshot(key: String): List<SensorUpdateSample> {
        val tracker = trackers[key] ?: return emptyList()
        return synchronized(tracker.history) { tracker.history.toList() }
    }

    private fun parseNumericValue(raw: String): Double? {
        val trimmed = raw.trim().lowercase()
        if (trimmed == "true") return 1.0
        if (trimmed == "false") return 0.0
        val match = NUMBER_REGEX.find(raw) ?: return null
        return match.value.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun observeValue(
        key: String,
        value: String,
        nowMs: Long,
        allowAutoDisable: Boolean,
    ): Double? {
        val existing = trackers[key]
        if (existing == null) {
            val initialPoll = getBestPollIntervalMs(key)
            val initialHistory = ArrayDeque<SensorUpdateSample>().apply {
                addLast(SensorUpdateSample(nowMs, value, parseNumericValue(value)))
            }
            trackers[key] = SensorChangeTracker(
                lastValue = value,
                lastChangeMs = nowMs,
                avgIntervalMs = null,
                unchangedPolls = 0,
                pollIntervalMs = initialPoll,
                nextPollMs = nowMs + initialPoll,
                history = initialHistory,
            )
            return null
        }

        if (existing.lastValue != value) {
            val deltaMs = (nowMs - existing.lastChangeMs).coerceAtLeast(10L)
            recordFastestInterval(key, deltaMs)

            val sample = SensorUpdateSample(nowMs, value, parseNumericValue(value))
            val computedAvg = synchronized(existing.history) {
                existing.history.addLast(sample)
                while (existing.history.size > MIN_HISTORY_SAMPLES &&
                    (nowMs - existing.history.first().timestampMs > MIN_HISTORY_WINDOW_MS ||
                        existing.history.size > MAX_HISTORY_SAMPLES)
                ) {
                    existing.history.removeFirst()
                }
                if (existing.history.size >= 2) {
                    val spanMs = (existing.history.last().timestampMs - existing.history.first().timestampMs)
                        .coerceAtLeast(10L)
                        .toDouble()
                    spanMs / (existing.history.size - 1)
                } else {
                    null
                }
            }
            val bestPoll = getBestPollIntervalMs(key)
            // Probe slightly faster right after a value change to discover if higher frequency is available
            val probePoll = (bestPoll / 2L).coerceAtLeast(MIN_POLL_INTERVAL_MS)
            existing.avgIntervalMs = computedAvg
            existing.lastValue = value
            existing.lastChangeMs = nowMs
            existing.unchangedPolls = 0
            existing.probeBurstRemaining = PROBE_BURST_READS
            existing.lastProbeMs = nowMs
            existing.pollIntervalMs = probePoll
            existing.nextPollMs = nowMs + probePoll
            updateFrequencyRating(key, computedAvg ?: deltaMs.toDouble())
        } else {
            existing.unchangedPolls += 1
            val elapsedSinceChangeMs = (nowMs - existing.lastChangeMs).coerceAtLeast(0L)
            if (allowAutoDisable && elapsedSinceChangeMs >= DEAD_SENSOR_TIMEOUT_MS) {
                autoDisableSensor(key, existing.lastValue)
                return null
            }
            if (existing.probeBurstRemaining > 0) {
                existing.probeBurstRemaining -= 1
                existing.pollIntervalMs = MIN_POLL_INTERVAL_MS
                existing.nextPollMs = nowMs + MIN_POLL_INTERVAL_MS
            } else {
                val nextInterval = min(existing.pollIntervalMs * 2L, MAX_POLL_INTERVAL_MS)
                existing.pollIntervalMs = nextInterval
                existing.nextPollMs = nowMs + nextInterval
            }
        }

        val learned = existing.avgIntervalMs ?: return null
        val elapsedSinceChange = (nowMs - existing.lastChangeMs).coerceAtLeast(0L).toDouble()
        val effective = max(learned, elapsedSinceChange)
        updateFrequencyRating(key, effective)
        return effective
    }

    private fun formatStatusMeta(key: String, effectiveIntervalMs: Double?): String {
        val freqClass = frequencyClasses[key] ?: SensorFrequencyClass.fromIntervalMs(effectiveIntervalMs)
        val freqTag = if (freqClass != SensorFrequencyClass.UNKNOWN) "[${freqClass.label}] " else ""
        val fastest = fastestIntervalsMs[key]
        val fastestSuffix = if (fastest != null) " · Min ${formatInterval(fastest.toDouble())}" else ""
        if (effectiveIntervalMs != null) {
            return "${freqTag}Intervall ${formatInterval(effectiveIntervalMs)}$fastestSuffix"
        }
        val tracker = trackers[key]
        return if (tracker != null && tracker.unchangedPolls > 0) {
            "${freqTag}statisch · Abfrage alle ${formatDurationShort(tracker.pollIntervalMs)}$fastestSuffix"
        } else {
            "${freqTag}statisch$fastestSuffix"
        }
    }

    /**
     * Maps an observed update interval in [0.01 s .. 36,000 s (10 h)] to green intensity in [0f, 1f]:
     * - 0.01 s (10 ms) -> 1.00 (strongest green)
     * - 1.0 s          -> 0.67
     * - 10.0 s         -> 0.50 (medium green, reference "deca-second")
     * - 600 s (10 min) -> 0.25
     * - 36,000 s (10h) -> 0.00 (dead / auto-disabled)
     */
    private fun computeGreenIntensity(intervalMs: Double?): Float {
        if (intervalMs == null || intervalMs >= DEAD_SENSOR_TIMEOUT_MS) return 0f
        val intervalSec = (intervalMs / 1000.0).coerceAtLeast(MIN_SENSOR_INTERVAL_SEC)
        val logSec = log10(intervalSec)
        val intensity = if (logSec <= 1.0) {
            // [log10(0.01) = -2.0 .. log10(10) = 1.0] -> [1.0 .. 0.5]
            0.5 + ((1.0 - logSec) / 3.0) * 0.5
        } else {
            // [log10(10) = 1.0 .. log10(36000) = 4.5563] -> [0.5 .. 0.0]
            val maxLog = log10(DEAD_SENSOR_TIMEOUT_MS / 1000.0)
            0.5 * ((maxLog - logSec) / (maxLog - 1.0))
        }
        return intensity.coerceIn(0.0, 1.0).toFloat()
    }

    private fun formatInterval(intervalMs: Double?): String {
        if (intervalMs == null) return "statisch"
        return when {
            intervalMs < 1000.0 -> "~%.0f ms".format(intervalMs)
            intervalMs < 60_000.0 -> "~%.1f s".format(intervalMs / 1000.0)
            intervalMs < 3_600_000.0 -> "~%.1f min".format(intervalMs / 60_000.0)
            else -> "~%.1f h".format(intervalMs / 3_600_000.0)
        }
    }

    private fun formatDurationShort(durationMs: Long): String {
        return when {
            durationMs < 1000L -> "$durationMs ms"
            durationMs < 60_000L -> "${durationMs / 1000L} s"
            else -> "${durationMs / 60_000L} min"
        }
    }

    private fun classifyCarProperty(prop: ReadableCarProperty): String {
        val name = prop.name.uppercase()
        return when {
            name.startsWith("INFO_") || name.contains("VIN") || name.contains("MAKE") || name.contains("MODEL") ->
                "Fahrzeuginfo"
            name.startsWith("EV_") || name.startsWith("FUEL_") || name.startsWith("RANGE_") ||
                name.contains("BATTERY") || name.contains("CHARGE") || name.contains("ENERGY") ->
                "Energie und Batterie"
            name.startsWith("PERF_") || name.contains("GEAR") || name.contains("IGNITION") ||
                name.contains("ENGINE") || name.contains("SPEED") || name.contains("BRAKE") ||
                name.contains("ACCELERATOR") || name.contains("CRUISE") || name.contains("ABS") ||
                name.contains("TRACTION") || name.contains("WHEEL") || name.contains("ODOMETER") ||
                name.contains("TURN_SIGNAL") || name.contains("HEADLIGHT") || name.contains("FOG_LIGHT") ||
                name.contains("HAZARD") || name.contains("DRIVE") ->
                "Fahrt und Antrieb"
            name.startsWith("HVAC_") || name.startsWith("ENV_") || name.contains("TEMP") ||
                name.contains("SEAT") || name.contains("DOOR") || name.contains("WINDOW") ||
                name.contains("MIRROR") || name.contains("CABIN") || name.contains("TIRE") ||
                name.contains("WIPER") || name.contains("DEFROST") || name.contains("NIGHT_MODE") ->
                "Klima, Innenraum und Karosserie"
            name.contains("DISPLAY") || name.contains("UNITS") || name.startsWith("AP_POWER") ||
                name.contains("BRIGHTNESS") || name.contains("TOLL") || name.contains("SAFETY") ->
                "System und Anzeige"
            else ->
                "Weitere Fahrzeug-Werte"
        }
    }

    private fun classifyHardwareSensor(sensor: ReadableHardwareSensor): String {
        return when (sensor.type) {
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_GRAVITY,
            Sensor.TYPE_LINEAR_ACCELERATION,
            Sensor.TYPE_SIGNIFICANT_MOTION,
            Sensor.TYPE_STEP_DETECTOR,
            Sensor.TYPE_STEP_COUNTER,
            Sensor.TYPE_ACCELEROMETER_LIMITED_AXES,
            Sensor.TYPE_GYROSCOPE_LIMITED_AXES -> "Bewegungssensoren"

            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_HINGE_ANGLE,
            Sensor.TYPE_HEADING -> "Position und Orientierung"

            Sensor.TYPE_LIGHT,
            Sensor.TYPE_AMBIENT_TEMPERATURE,
            Sensor.TYPE_PRESSURE,
            Sensor.TYPE_RELATIVE_HUMIDITY -> "Umgebungssensoren"

            else -> "Weitere Hardware-Sensoren"
        }
    }

    override fun onCleared() {
        super.onCleared()
        sensors?.setGyroViewActive(false)
        unregisterCarCallbacks()
        scheduler.shutdownNow()
    }
}
