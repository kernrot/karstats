package de.kernrot.carstats.automotive

import android.content.Context
import android.content.Context.SENSOR_SERVICE
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.util.concurrent.ConcurrentHashMap

data class SensorUpdateSample(
    val timestampMs: Long,
    val rawValue: String,
    val numericValue: Double?,
)

data class ReadableHardwareSensor(
    val type: Int,
    val name: String,
    val value: String,
    val avgIntervalMs: Double? = null,
    val fastestIntervalMs: Long? = null,
    val lastChangeMs: Long = 0L,
    val history: List<SensorUpdateSample> = emptyList(),
    val isGyro: Boolean = false,
)

class SensorWrapper(context: Context) : SensorEventListener {

    companion object {
        private lateinit var sensorsManager: SensorManager

        fun isGyroSensor(sensor: Sensor): Boolean {
            val lower = sensor.name.lowercase()
            return sensor.type == Sensor.TYPE_GYROSCOPE ||
                sensor.type == Sensor.TYPE_GYROSCOPE_UNCALIBRATED ||
                sensor.type == Sensor.TYPE_GYROSCOPE_LIMITED_AXES ||
                sensor.type == Sensor.TYPE_GYROSCOPE_LIMITED_AXES_UNCALIBRATED ||
                sensor.type == Sensor.TYPE_ACCELEROMETER ||
                sensor.type == Sensor.TYPE_ACCELEROMETER_UNCALIBRATED ||
                sensor.type == Sensor.TYPE_ACCELEROMETER_LIMITED_AXES ||
                sensor.type == Sensor.TYPE_ACCELEROMETER_LIMITED_AXES_UNCALIBRATED ||
                sensor.type == Sensor.TYPE_GRAVITY ||
                sensor.type == Sensor.TYPE_LINEAR_ACCELERATION ||
                sensor.type == Sensor.TYPE_MAGNETIC_FIELD ||
                sensor.type == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED ||
                sensor.type == Sensor.TYPE_ROTATION_VECTOR ||
                sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
                sensor.type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR ||
                sensor.type == Sensor.TYPE_POSE_6DOF ||
                lower.contains("gyro") ||
                lower.contains("accel") ||
                lower.contains("magnet") ||
                lower.contains("gravity") ||
                lower.contains("rotation")
        }
    }

    lateinit var sensorsList: List<Sensor>
    private var gyroSensorsList: List<Sensor> = emptyList()
    private val gyroSensorsByKey = ConcurrentHashMap<String, Sensor>()
    private val enabledGyroKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val sensorsActive = ConcurrentHashMap<String, String>()
    private val readableSensorsMap = ConcurrentHashMap<String, ReadableHardwareSensor>()
    private val gyroReadableSensorsMap = ConcurrentHashMap<String, ReadableHardwareSensor>()

    @Volatile
    private var gyroViewActive: Boolean = false

    fun getReadableSensors(): List<Pair<String, String>> {
        return sensorsActive.entries
            .map { it.key to it.value }
            .sortedBy { it.first }
    }

    fun getStructuredReadableSensors(): List<ReadableHardwareSensor> {
        return readableSensorsMap.values
            .sortedWith(compareBy<ReadableHardwareSensor> { it.type }.thenBy { it.name })
    }

    fun getGyroReadableSensors(): List<ReadableHardwareSensor> {
        return gyroReadableSensorsMap.values
            .sortedWith(compareBy<ReadableHardwareSensor> { it.type }.thenBy { it.name })
    }

    fun getGyroSensorCount(): Int = gyroSensorsList.size

    @Synchronized
    fun setGyroSensorEnabled(gyroKey: String, enabled: Boolean) {
        val sensor = gyroSensorsByKey[gyroKey] ?: return
        if (enabled) {
            enabledGyroKeys.add(gyroKey)
            if (gyroViewActive) {
                sensorsManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
        } else {
            enabledGyroKeys.remove(gyroKey)
            sensorsManager.unregisterListener(this, sensor)
        }
    }

    @Synchronized
    fun setGyroViewActive(active: Boolean) {
        if (gyroViewActive == active) return
        gyroViewActive = active
        if (active) {
            for (gyroKey in enabledGyroKeys) {
                val sensor = gyroSensorsByKey[gyroKey] ?: continue
                sensorsManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
        } else {
            for (sensor in gyroSensorsList) {
                sensorsManager.unregisterListener(this, sensor)
            }
        }
    }

    var sensorTemperatureAmbient: Float = 0.0f
    @Volatile
    private var hasAmbientTemperature: Boolean = false
    var sensorLight: Float = 0.0f

    fun getAmbientTemperatureC(): Float? {
        return if (hasAmbientTemperature && sensorTemperatureAmbient.isFinite()) {
            sensorTemperatureAmbient
        } else {
            null
        }
    }

    init {
        sensorsManager = context.getSystemService(SENSOR_SERVICE) as SensorManager
        val initNowMs = System.currentTimeMillis()

        val allSensors = sensorsManager.getSensorList(Sensor.TYPE_ALL)
            .sortedWith(compareBy<Sensor> { it.type }.thenBy { it.name })

        gyroSensorsList = allSensors.filter { isGyroSensor(it) }
        sensorsList = allSensors.filter { !isGyroSensor(it) }

        // Pre-populate gyro sensors as listed but NOT registered by default
        for (sensor in gyroSensorsList) {
            val gyroKey = "gyro:${sensor.type}:${sensor.name}"
            gyroSensorsByKey[gyroKey] = sensor
            val sensorKey = "[" + sensor.type.toString() + "] " + sensor.name
            gyroReadableSensorsMap.putIfAbsent(
                sensorKey,
                ReadableHardwareSensor(
                    type = sensor.type,
                    name = sensor.name,
                    value = "wartet...",
                    avgIntervalMs = null,
                    fastestIntervalMs = null,
                    lastChangeMs = initNowMs,
                    history = emptyList(),
                    isGyro = true,
                )
            )
        }

        val registeredSet = linkedSetOf<Sensor>()
        sensorsList.forEach { sensor ->
            if (sensorsManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)) {
                registeredSet.add(sensor)
            }
        }

        val defaultTypes = listOf(
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PRESSURE,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_RELATIVE_HUMIDITY,
            Sensor.TYPE_AMBIENT_TEMPERATURE,
        )
        for (type in defaultTypes) {
            val defaultSensor = sensorsManager.getDefaultSensor(type)
            if (defaultSensor != null && !isGyroSensor(defaultSensor) && defaultSensor !in registeredSet) {
                if (sensorsManager.registerListener(this, defaultSensor, SensorManager.SENSOR_DELAY_GAME)) {
                    registeredSet.add(defaultSensor)
                }
            }
        }

        for (sensor in registeredSet) {
            val sensorKey = "[" + sensor.type.toString() + "] " + sensor.name
            readableSensorsMap.putIfAbsent(
                sensorKey,
                ReadableHardwareSensor(
                    type = sensor.type,
                    name = sensor.name,
                    value = "wartet...",
                    avgIntervalMs = null,
                    fastestIntervalMs = null,
                    lastChangeMs = initNowMs,
                    history = emptyList(),
                    isGyro = false,
                )
            )
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor == null) return

        val gyro = isGyroSensor(event.sensor)
        if (gyro) {
            val gyroKey = "gyro:${event.sensor.type}:${event.sensor.name}"
            if (!gyroViewActive || gyroKey !in enabledGyroKeys) return
        }

        if (event.sensor.type == Sensor.TYPE_AMBIENT_TEMPERATURE) {
            sensorTemperatureAmbient = event.values[0]
            hasAmbientTemperature = true
        }
        if (event.sensor.type == Sensor.TYPE_LIGHT) {
            sensorLight = event.values[0]
        }

        try {
            val sensorName = "[" + event.sensor.type.toString() + "] " + event.sensor.name
            val sensorValue = "[" + event.values.joinToString("; ") { "%.3f".format(it).trimEnd('0').trimEnd('.') } + "]"
            val nowMs = System.currentTimeMillis()
            val targetMap = if (gyro) gyroReadableSensorsMap else readableSensorsMap

            if (!gyro) {
                sensorsActive[sensorName] = sensorValue
            }

            val previous = targetMap[sensorName]
            val firstNumeric = event.values.firstOrNull()?.toDouble()?.takeIf { it.isFinite() }
            val updatedSensor = if (previous == null || previous.history.isEmpty()) {
                val initialSample = SensorUpdateSample(nowMs, sensorValue, firstNumeric)
                ReadableHardwareSensor(
                    type = event.sensor.type,
                    name = event.sensor.name,
                    value = sensorValue,
                    avgIntervalMs = null,
                    fastestIntervalMs = null,
                    lastChangeMs = nowMs,
                    history = listOf(initialSample),
                    isGyro = gyro,
                )
            } else if (previous.value != sensorValue) {
                val deltaMs = (nowMs - previous.lastChangeMs).coerceAtLeast(10L)
                val newFastest = previous.fastestIntervalMs?.let { minOf(it, deltaMs) } ?: deltaMs
                val newSample = SensorUpdateSample(nowMs, sensorValue, firstNumeric)
                val mutableHistory = previous.history.toMutableList()
                mutableHistory.add(newSample)
                while (mutableHistory.size > 10 &&
                    (nowMs - mutableHistory.first().timestampMs > 10_000L || mutableHistory.size > 500)
                ) {
                    mutableHistory.removeAt(0)
                }
                val newHistory = mutableHistory.toList()
                val newAvg = if (newHistory.size >= 2) {
                    val spanMs = (newHistory.last().timestampMs - newHistory.first().timestampMs)
                        .coerceAtLeast(10L)
                        .toDouble()
                    spanMs / (newHistory.size - 1)
                } else {
                    null
                }
                previous.copy(
                    value = sensorValue,
                    avgIntervalMs = newAvg,
                    fastestIntervalMs = newFastest,
                    lastChangeMs = nowMs,
                    history = newHistory,
                    isGyro = gyro,
                )
            } else {
                previous
            }
            targetMap[sensorName] = updatedSensor
        } catch (_: Exception) {
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
