package de.kernrot.carstats.ui.car

import android.car.VehicleIgnitionState
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class DrivingState(val label: String) {
    DRIVE("FAHRT"),
    CHARGE("LADEN"),
    PARKED("GEPARKT"),
    UNKNOWN("UNBEKANNT"),
}

enum class TemperatureSource(val symbol: String) {
    OUTSIDE("\uD83C\uDF24"), // 🌤 Outside (ENV_OUTSIDE_TEMPERATURE)
    AMBIENT("\uD83C\uDFE0"), // 🏠 Ambient / Cabin (TYPE_AMBIENT_TEMPERATURE)
    NONE(""),
}

data class CarUiState(
    val vehicleTitle: String = "Fahrzeug",
    val make: String = "—",
    val model: String = "—",
    val modelYear: String = "—",
    val fuelTypes: String = "—",
    val connectorTypes: String = "—",
    val dimensionsAndWeight: String? = null,
    val tireInfo: String? = null,
    val distanceUnitLabel: String = "km",
    val useMiles: Boolean = false,
    val drivingState: DrivingState = DrivingState.UNKNOWN,
    val gearLabel: String = "—",
    val ignitionLabel: String = "—",
    val outsideTempC: Float? = null,
    val temperatureSource: TemperatureSource = TemperatureSource.NONE,
    val speedMs: Float? = null,
    val gpsSpeedMs: Float? = null,
    val gpsLatitude: Double? = null,
    val gpsLongitude: Double? = null,
    val gpsAltitudeM: Double? = null,
    val gpsLocationAccuracyM: Float? = null,
    val gpsSpeedAccuracyMs: Float? = null,
    val gpsTimeLabel: String = "—",
    val powerKw: Float? = null,
    val instConsumptionPer100: Float? = null,
    val batteryLevelKwh: Float? = null,
    val batteryCapacityKwh: Float? = null,
    val socPercent: Float? = null,
    val rangeKm: Float? = null,
    val chargePortConnected: Boolean? = null,
    val chargeSessionEnergyKwh: Double = 0.0,
    val chargeSessionStartSoc: Float? = null,
    val chargeSessionDurationMs: Long = 0L,
    val tripDistanceKm: Double = 0.0,
    val tripDriveTimeMs: Long = 0L,
    val tripUsedEnergyKwh: Double = 0.0,
    val tripRecuperatedEnergyKwh: Double = 0.0,
    val tripAvgConsumptionPer100: Double? = null,
    val tripAvgSpeedKmh: Double? = null,
    val isDriving: Boolean = false,
)

class CarViewModel : ViewModel() {

    companion object {
        private const val MILES_PER_KM = 0.621371192
        private const val MAX_INTEGRATION_DELTA_SEC = 10.0
    }

    private val _uiState = MutableLiveData(CarUiState())
    val uiState: LiveData<CarUiState> = _uiState

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val stateLock = Any()

    private var carWrapper: CarWrapper? = null
    private var gpsWrapper: GpsWrapper? = null
    private var sensorWrapper: SensorWrapper? = null
    private var propertyManager: CarPropertyManager? = null
    private var callbackRegistered = false

    // Static metadata
    private var make: String = "—"
    private var model: String = "—"
    private var modelYear: String = "—"
    private var fuelTypes: String = "—"
    private var connectorTypes: String = "—"
    private var dimensionsAndWeight: String? = null
    private var tireInfo: String? = null
    private var batteryCapacityKwh: Float? = null
    private var useMiles: Boolean = false

    // Live raw values
    private var speedMs: Float? = null
    private var powerKw: Float? = null
    private var gearCode: Int? = null
    private var ignitionCode: Int? = null
    private var chargePortConnected: Boolean? = null
    private var batteryLevelKwh: Float? = null
    private var rangeKm: Float? = null
    private var outsideTempC: Float? = null

    // Integration timestamps (nanoseconds from System.nanoTime())
    private var lastSpeedUpdateNs: Long = 0L
    private var lastPowerUpdateNs: Long = 0L

    // Trip counters
    private var tripDistanceKm: Double = 0.0
    private var tripDriveTimeMs: Long = 0L
    private var tripUsedEnergyKwh: Double = 0.0
    private var tripRecuperatedEnergyKwh: Double = 0.0

    // Charging session counters
    private var chargeSessionEnergyKwh: Double = 0.0
    private var chargeSessionStartSoc: Float? = null
    private var chargeSessionStartMs: Long? = null

    private val propertyCallback = object : CarPropertyManager.CarPropertyEventCallback {
        override fun onChangeEvent(value: CarPropertyValue<*>) {
            if (value.status != CarPropertyValue.STATUS_AVAILABLE) return
            handlePropertyValue(value.propertyId, value.value)
        }

        override fun onErrorEvent(propId: Int, zone: Int) = Unit
    }

    private val trackedProperties = listOf(
        VehiclePropertyIds.PERF_VEHICLE_SPEED to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.EV_BATTERY_INSTANTANEOUS_CHARGE_RATE to CarPropertyManager.SENSOR_RATE_FAST,
        VehiclePropertyIds.GEAR_SELECTION to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.EV_CHARGE_PORT_CONNECTED to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.EV_BATTERY_LEVEL to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.RANGE_REMAINING to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.IGNITION_STATE to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE to CarPropertyManager.SENSOR_RATE_ONCHANGE,
        VehiclePropertyIds.TIRE_PRESSURE to CarPropertyManager.SENSOR_RATE_ONCHANGE,
    )

    init {
        scheduler.scheduleWithFixedDelay(
            { publishState() },
            1,
            1,
            TimeUnit.SECONDS
        )
    }

    fun emitCar(car: CarWrapper) {
        synchronized(stateLock) {
            if (carWrapper === car && callbackRegistered) return
            unregisterCallbacksLocked()
            carWrapper = car
            propertyManager = car.getPropertyManagerOrNull()
        }

        scheduler.execute {
            loadInitialSnapshot(car)
            registerCallbacks()
            publishState()
        }
    }

    fun emitGps(gps: GpsWrapper) {
        synchronized(stateLock) {
            gpsWrapper = gps
        }
        publishState()
    }

    fun emitSensors(sensors: SensorWrapper) {
        synchronized(stateLock) {
            sensorWrapper = sensors
        }
        publishState()
    }

    fun refreshAfterPermissions() {
        val car = synchronized(stateLock) { carWrapper } ?: return
        scheduler.execute {
            synchronized(stateLock) {
                unregisterCallbacksLocked()
            }
            loadInitialSnapshot(car)
            registerCallbacks()
            publishState()
        }
    }

    fun resetTrip() {
        synchronized(stateLock) {
            tripDistanceKm = 0.0
            tripDriveTimeMs = 0L
            tripUsedEnergyKwh = 0.0
            tripRecuperatedEnergyKwh = 0.0
        }
        publishState()
    }

    private fun loadInitialSnapshot(car: CarWrapper) {
        car.getVehicleInfo()

        val cap = car.getBatteryCapacitySpec().takeIf { it.isFinite() && it > 0f }
        val batt = car.getBatteryEnergy().takeIf { it.isFinite() && it >= 0f }
        val rng = car.getRange().takeIf { it.isFinite() && it >= 0f }
        val spd = car.getSpeed().takeIf { it.isFinite() }
        val temp = car.getTemperatureEnv().takeIf { it.isFinite() }
        val pwr = car.getInstantaneousPowerKw()
        val port = car.isChargePortConnected()
        val ign = car.getIgnitionStateCode()
        val gear = car.getGearCode()

        synchronized(stateLock) {
            make = car.carInfoMake.takeIf { it.isNotBlank() && !it.startsWith("carString") } ?: "—"
            model = car.carInfoModel.takeIf { it.isNotBlank() && !it.startsWith("carString") } ?: "—"
            modelYear = if (car.carInfoMYear > 1990) car.carInfoMYear.toString() else "—"
            fuelTypes = car.getFuelTypeSummary()
            connectorTypes = car.getEvConnectorTypesSummary()
            dimensionsAndWeight = car.getDimensionsAndWeightSummary()
            tireInfo = car.getTirePressureSummary()
            useMiles = car.isDistanceUnitMiles()

            batteryCapacityKwh = cap
            batteryLevelKwh = batt
            rangeKm = rng
            speedMs = spd
            outsideTempC = temp
            powerKw = pwr
            chargePortConnected = port
            ignitionCode = ign
            gearCode = gear

            if (port == true && chargeSessionStartMs == null) {
                chargeSessionStartMs = System.currentTimeMillis()
                chargeSessionStartSoc = computeSocLocked()
            }
        }
    }

    private fun registerCallbacks() {
        val manager = synchronized(stateLock) { propertyManager } ?: return
        var anyRegistered = false
        for ((propId, rate) in trackedProperties) {
            try {
                if (manager.registerCallback(propertyCallback, propId, rate)) {
                    anyRegistered = true
                }
            } catch (_: Exception) {
                // Property unsupported or missing permission on this vehicle
            }
        }
        synchronized(stateLock) {
            callbackRegistered = anyRegistered
        }
    }

    private fun handlePropertyValue(propertyId: Int, rawValue: Any?) {
        val nowNs = System.nanoTime()
        synchronized(stateLock) {
            when (propertyId) {
                VehiclePropertyIds.PERF_VEHICLE_SPEED -> {
                    val newSpeed = (rawValue as? Number)?.toFloat() ?: return
                    if (!newSpeed.isFinite()) return
                    if (lastSpeedUpdateNs > 0L) {
                        val deltaSec = (nowNs - lastSpeedUpdateNs) / 1_000_000_000.0
                        if (deltaSec > 0.0 && deltaSec <= MAX_INTEGRATION_DELTA_SEC) {
                            val avgSpeedMs = ((speedMs ?: newSpeed) + newSpeed) / 2.0
                            val absSpeedMs = abs(avgSpeedMs)
                            if (absSpeedMs > 0.1) {
                                tripDistanceKm += (absSpeedMs * deltaSec) / 1000.0
                                tripDriveTimeMs += (deltaSec * 1000.0).toLong()
                            }
                        }
                    }
                    speedMs = newSpeed
                    lastSpeedUpdateNs = nowNs
                }

                VehiclePropertyIds.EV_BATTERY_INSTANTANEOUS_CHARGE_RATE -> {
                    val rawMw = (rawValue as? Number)?.toFloat() ?: return
                    if (!rawMw.isFinite()) return
                    // AAOS reports mW; positive = charging/recuperation, negative = discharging
                    val newPowerKw = rawMw / 1_000_000f
                    if (lastPowerUpdateNs > 0L) {
                        val deltaHours = (nowNs - lastPowerUpdateNs) / 3_600_000_000_000.0
                        val deltaSec = (nowNs - lastPowerUpdateNs) / 1_000_000_000.0
                        if (deltaSec > 0.0 && deltaSec <= MAX_INTEGRATION_DELTA_SEC) {
                            val avgPowerKw = ((powerKw ?: newPowerKw) + newPowerKw) / 2.0
                            val energyKwh = avgPowerKw * deltaHours
                            if (chargePortConnected == true) {
                                if (energyKwh > 0.0) {
                                    chargeSessionEnergyKwh += energyKwh
                                }
                            } else if (computeDrivingStateLocked() == DrivingState.DRIVE) {
                                if (energyKwh < 0.0) {
                                    tripUsedEnergyKwh += abs(energyKwh)
                                } else if (energyKwh > 0.0) {
                                    tripRecuperatedEnergyKwh += energyKwh
                                }
                            }
                        }
                    }
                    powerKw = newPowerKw
                    lastPowerUpdateNs = nowNs
                }

                VehiclePropertyIds.GEAR_SELECTION -> {
                    gearCode = (rawValue as? Number)?.toInt()
                }

                VehiclePropertyIds.IGNITION_STATE -> {
                    ignitionCode = (rawValue as? Number)?.toInt()
                }

                VehiclePropertyIds.EV_CHARGE_PORT_CONNECTED -> {
                    val connected = rawValue as? Boolean ?: return
                    val wasConnected = chargePortConnected
                    chargePortConnected = connected
                    if (connected && wasConnected != true) {
                        chargeSessionEnergyKwh = 0.0
                        chargeSessionStartSoc = computeSocLocked()
                        chargeSessionStartMs = System.currentTimeMillis()
                    } else if (!connected) {
                        chargeSessionStartMs = null
                    }
                }

                VehiclePropertyIds.EV_BATTERY_LEVEL -> {
                    val wh = (rawValue as? Number)?.toFloat() ?: return
                    if (wh.isFinite() && wh >= 0f) {
                        batteryLevelKwh = wh / 1000f
                    }
                }

                VehiclePropertyIds.RANGE_REMAINING -> {
                    val meters = (rawValue as? Number)?.toFloat() ?: return
                    if (meters.isFinite() && meters >= 0f) {
                        rangeKm = meters / 1000f
                    }
                }

                VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE -> {
                    val temp = (rawValue as? Number)?.toFloat() ?: return
                    if (temp.isFinite()) {
                        outsideTempC = temp
                    }
                }

                VehiclePropertyIds.TIRE_PRESSURE -> {
                    tireInfo = carWrapper?.getTirePressureSummary()
                }
            }
        }
        publishState()
    }

    private fun computeSocLocked(): Float? {
        val level = batteryLevelKwh ?: return null
        val cap = batteryCapacityKwh ?: return null
        if (cap <= 0f) return null
        return ((level / cap) * 100f).coerceIn(0f, 100f)
    }

    private fun computeDrivingStateLocked(): DrivingState {
        return when {
            chargePortConnected == true -> DrivingState.CHARGE
            ignitionCode == VehicleIgnitionState.START -> DrivingState.DRIVE
            ignitionCode != null && ignitionCode != VehicleIgnitionState.UNDEFINED -> DrivingState.PARKED
            else -> DrivingState.UNKNOWN
        }
    }

    private fun publishState() {
        val snapshot = synchronized(stateLock) {
            val car = carWrapper
            val drivingState = computeDrivingStateLocked()
            val soc = computeSocLocked()
            val speedKmh = speedMs?.let { abs(it) * 3.6f }
            val netUsedKwh = (tripUsedEnergyKwh - tripRecuperatedEnergyKwh).coerceAtLeast(0.0)

            val distUnitFactor = if (useMiles) MILES_PER_KM else 1.0
            val displayTripDistance = tripDistanceKm * distUnitFactor

            val instCons = if (powerKw != null && speedKmh != null && speedKmh >= 1.0f && chargePortConnected != true) {
                // Positive consumption when discharging (powerKw < 0), negative when recuperating
                val dischargeKw = -powerKw!!
                val speedInUnitPerHour = speedKmh * distUnitFactor.toFloat()
                (dischargeKw / speedInUnitPerHour) * 100f
            } else {
                null
            }

            val avgCons = if (displayTripDistance >= 0.05) {
                (netUsedKwh / displayTripDistance) * 100.0
            } else {
                null
            }

            val avgSpeed = if (tripDriveTimeMs >= 1000L) {
                displayTripDistance / (tripDriveTimeMs / 3_600_000.0)
            } else {
                null
            }

            val chargeDuration = chargeSessionStartMs?.let {
                (System.currentTimeMillis() - it).coerceAtLeast(0L)
            } ?: 0L

            val titleParts = listOf(make, model, modelYear).filter { it != "—" }
            val title = if (titleParts.isNotEmpty()) titleParts.joinToString(" ") else "Fahrzeug"

            val currentGps = gpsWrapper
            val liveGpsSpeedMs = if (currentGps != null &&
                Duration.between(currentGps.changed, LocalDateTime.now()).toMillis() < 1000L
            ) {
                currentGps.speed
            } else {
                null
            }
            val gpsTimeStr = if (currentGps != null && currentGps.time != LocalDateTime.MIN) {
                currentGps.time.format(timeFormatter)
            } else {
                "—"
            }

            val ambientFallback = sensorWrapper?.getAmbientTemperatureC()
            val (resolvedTemp, tempSource) = when {
                outsideTempC != null -> outsideTempC to TemperatureSource.OUTSIDE
                ambientFallback != null -> ambientFallback to TemperatureSource.AMBIENT
                else -> null to TemperatureSource.NONE
            }

            CarUiState(
                vehicleTitle = title,
                make = make,
                model = model,
                modelYear = modelYear,
                fuelTypes = fuelTypes,
                connectorTypes = connectorTypes,
                dimensionsAndWeight = dimensionsAndWeight,
                tireInfo = tireInfo,
                distanceUnitLabel = if (useMiles) "mi" else "km",
                useMiles = useMiles,
                drivingState = drivingState,
                gearLabel = car?.getGearLabel(gearCode) ?: "—",
                ignitionLabel = car?.getIgnitionLabel(ignitionCode) ?: "—",
                outsideTempC = resolvedTemp,
                temperatureSource = tempSource,
                speedMs = speedMs,
                gpsSpeedMs = liveGpsSpeedMs,
                gpsLatitude = currentGps?.latitude,
                gpsLongitude = currentGps?.longitude,
                gpsAltitudeM = currentGps?.altitude,
                gpsLocationAccuracyM = currentGps?.locationAccuracy,
                gpsSpeedAccuracyMs = currentGps?.speedAccuracy,
                gpsTimeLabel = gpsTimeStr,
                powerKw = powerKw,
                instConsumptionPer100 = instCons,
                batteryLevelKwh = batteryLevelKwh,
                batteryCapacityKwh = batteryCapacityKwh,
                socPercent = soc,
                rangeKm = rangeKm,
                chargePortConnected = chargePortConnected,
                chargeSessionEnergyKwh = chargeSessionEnergyKwh,
                chargeSessionStartSoc = chargeSessionStartSoc,
                chargeSessionDurationMs = chargeDuration,
                tripDistanceKm = tripDistanceKm,
                tripDriveTimeMs = tripDriveTimeMs,
                tripUsedEnergyKwh = tripUsedEnergyKwh,
                tripRecuperatedEnergyKwh = tripRecuperatedEnergyKwh,
                tripAvgConsumptionPer100 = avgCons,
                tripAvgSpeedKmh = avgSpeed,
                isDriving = (speedMs?.let { abs(it) > 0.1f } ?: false),
            )
        }
        _uiState.postValue(snapshot)
    }

    private fun unregisterCallbacksLocked() {
        if (callbackRegistered) {
            try {
                propertyManager?.unregisterCallback(propertyCallback)
            } catch (_: Exception) {
            }
            callbackRegistered = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        synchronized(stateLock) {
            unregisterCallbacksLocked()
        }
        scheduler.shutdownNow()
    }
}
