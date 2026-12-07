package de.kernrot.carstats.automotive

import android.car.Car
import android.car.EvConnectorType
import android.car.FuelType
import android.car.VehicleAreaWheel
import android.car.VehicleGear
import android.car.VehicleIgnitionState
import android.car.VehiclePropertyIds
import android.car.VehicleUnit
import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import android.os.Build
import android.util.ArraySet
import kotlin.Float.Companion.NaN

private const val FACTOR_KILO = 1000f

data class ReadableCarProperty(
    val propertyId: Int,
    val name: String,
    val areaId: Int,
    val value: String,
    val typeName: String,
)

class CarWrapper(context: Context) {

    companion object {
        private var car: Car? = null
        private var carPropertyManager: CarPropertyManager? = null
    }

    public fun getCar(): Car? { return car }

    fun getPropertyManagerOrNull(): CarPropertyManager? {
        return carPropertyManager
    }

    fun getInstantaneousPowerKw(): Float? {
        val manager = carPropertyManager ?: return null
        return try {
            val rawMw = manager.getFloatProperty(
                VehiclePropertyIds.EV_BATTERY_INSTANTANEOUS_CHARGE_RATE,
                0
            )
            if (rawMw.isFinite()) rawMw / 1_000_000f else null
        } catch (_: Throwable) {
            null
        }
    }

    fun isChargePortConnected(): Boolean? {
        val manager = carPropertyManager ?: return null
        return try {
            manager.getBooleanProperty(VehiclePropertyIds.EV_CHARGE_PORT_CONNECTED, 0)
        } catch (_: Throwable) {
            null
        }
    }

    fun isDistanceUnitMiles(): Boolean {
        val manager = carPropertyManager ?: return false
        return try {
            manager.getIntProperty(VehiclePropertyIds.DISTANCE_DISPLAY_UNITS, 0) == VehicleUnit.MILE
        } catch (_: Throwable) {
            false
        }
    }

    fun getIgnitionStateCode(): Int? {
        val manager = carPropertyManager ?: return null
        return try {
            manager.getIntProperty(VehiclePropertyIds.IGNITION_STATE, 0)
        } catch (_: Throwable) {
            null
        }
    }

    fun getGearCode(): Int? {
        val manager = carPropertyManager ?: return null
        return try {
            manager.getIntProperty(VehiclePropertyIds.GEAR_SELECTION, 0)
        } catch (_: Throwable) {
            null
        }
    }

    fun getGearLabel(code: Int?): String {
        if (code == null) return "—"
        return vehicleGearStates[code]?.uppercase() ?: "UNKNOWN"
    }

    fun getIgnitionLabel(code: Int?): String {
        if (code == null) return "—"
        return vehicleIgnitionStates[code] ?: "UNKNOWN"
    }

    fun getFuelTypeSummary(): String {
        return try {
            val indices = getIntArrayProperty(VehiclePropertyIds.INFO_FUEL_TYPE)
            val labels = getFuelTypesFromIndices(indices)
            labels.ifBlank { "—" }
        } catch (_: Exception) {
            "—"
        }
    }

    fun getEvConnectorTypesSummary(): String {
        return try {
            val connectors = getIntArrayProperty(VehiclePropertyIds.INFO_EV_CONNECTOR_TYPE)
            val labels = connectors.toList().mapNotNull { evConnectorTypes[it] }
            if (labels.isEmpty()) "—" else labels.joinToString(", ")
        } catch (_: Exception) {
            "—"
        }
    }

    fun getDimensionsAndWeightSummary(): String? {
        val parts = mutableListOf<String>()
        try {
            val dims = getIntArrayProperty(VehiclePropertyIds.INFO_EXTERIOR_DIMENSIONS)
            // AAOS order (mm): [0] height, [1] length, [2] width
            val lengthMm = dims.getOrNull(1)?.takeIf { it > 0 }
            val widthMm = dims.getOrNull(2)?.takeIf { it > 0 }
            val heightMm = dims.getOrNull(0)?.takeIf { it > 0 }
            if (lengthMm != null) parts.add("L %.2f m".format(lengthMm / 1000.0))
            if (widthMm != null) parts.add("B %.2f m".format(widthMm / 1000.0))
            if (heightMm != null) parts.add("H %.2f m".format(heightMm / 1000.0))
        } catch (_: Exception) {
        }

        try {
            val weightKg = getIntProperty(VehiclePropertyIds.VEHICLE_CURB_WEIGHT)
            if (weightKg > 0) {
                parts.add("$weightKg kg")
            }
        } catch (_: Exception) {
        }

        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    fun getTirePressureSummary(): String? {
        val manager = getPropertyManagerOrNull() ?: return null
        val displayUnit = try {
            manager.getIntProperty(VehiclePropertyIds.TIRE_PRESSURE_DISPLAY_UNITS, 0)
        } catch (_: Exception) {
            VehicleUnit.BAR
        }

        fun formatPressure(kpa: Float): String {
            return when (displayUnit) {
                VehicleUnit.PSI -> "%.1f psi".format(kpa * 0.1450377f)
                VehicleUnit.KILOPASCAL -> "%.0f kPa".format(kpa)
                else -> "%.2f bar".format(kpa / 100f)
            }
        }

        val wheels = listOf(
            VehicleAreaWheel.WHEEL_LEFT_FRONT to "VL",
            VehicleAreaWheel.WHEEL_RIGHT_FRONT to "VR",
            VehicleAreaWheel.WHEEL_LEFT_REAR to "HL",
            VehicleAreaWheel.WHEEL_RIGHT_REAR to "HR",
        )

        val parts = mutableListOf<String>()
        for ((areaId, label) in wheels) {
            try {
                val kpa = manager.getFloatProperty(VehiclePropertyIds.TIRE_PRESSURE, areaId)
                if (kpa.isFinite() && kpa > 0f) {
                    parts.add("$label ${formatPressure(kpa)}")
                }
            } catch (_: Exception) {
            }
        }

        // Fallback if OEM exposes TIRE_PRESSURE on global/unknown area 0
        if (parts.isEmpty()) {
            try {
                val kpa = manager.getFloatProperty(VehiclePropertyIds.TIRE_PRESSURE, VehicleAreaWheel.WHEEL_UNKNOWN)
                if (kpa.isFinite() && kpa > 0f) {
                    parts.add(formatPressure(kpa))
                }
            } catch (_: Exception) {
            }
        }

        try {
            val minKpa = manager.getFloatProperty(VehiclePropertyIds.CRITICALLY_LOW_TIRE_PRESSURE, 0)
            if (minKpa.isFinite() && minKpa > 0f) {
                parts.add("Min ${formatPressure(minKpa)}")
            }
        } catch (_: Exception) {
        }

        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    var carInfo = false
    var carInfoMake: String = "unknown Make"
    var carInfoModel: String = "unknown Model"
    var carInfoMYear: Int = 1990
    var carInfoFuelType: IntArray = intArrayOf()

    var carUserPlate: String ="unknown Plate"
    var carPackageInstallUuid: String ="unknown Uuid"

    var carPackageName: String = "unknown CarStats PackageName"
    var carPackageVer: String ="unknown PackageVersion"


    fun getVehicleInfo(): String {

        if(!carInfo) {
            try {
                carInfoMake = getStringProperty(VehiclePropertyIds.INFO_MAKE)
                carInfoModel = getStringProperty(VehiclePropertyIds.INFO_MODEL)
                carInfoMYear = getIntProperty(VehiclePropertyIds.INFO_MODEL_YEAR)
                carInfoFuelType = getIntArrayProperty(VehiclePropertyIds.INFO_FUEL_TYPE)
                carInfo = true
            } catch (e: Exception) {
                statusDict[0] = e.message.toString()
            }
        }

            val info: Array<String> = arrayOf(
                carInfoMake,
                carInfoModel,
                carInfoMYear.toString(),
                getFuelTypesFromIndices(carInfoFuelType),
            )
            return info.joinToString(separator = " | ")
    }
    val statusDict: MutableMap<Int, String> = mutableMapOf()

    init {

        val p =  context.packageManager.getPackageInfo(context.packageName, 0)
        carPackageName = p.packageName
        carPackageVer = p.versionName ?: "unknown PackageVersion"

        carPackageInstallUuid = context.getSharedPreferences("CarStats", Context.MODE_PRIVATE).getString("uuid","unknown Uuid")?:"unknown Uuid";
        carUserPlate = context.getSharedPreferences("CarStats", Context.MODE_PRIVATE).getString("plate", carPackageInstallUuid.reversed().take(12).reversed())?:"unknown Plate";

        try {
            val createdCar = Car.createCar(context)
            car = createdCar
            carPropertyManager = createdCar?.getCarManager(Car.PROPERTY_SERVICE) as? CarPropertyManager
        } catch (e: Throwable) {
            car = null
            carPropertyManager = null
            statusDict[0] = "android.car unavailable: ${e.message ?: e::class.simpleName}"
        }
    }

    fun <T>getProperty(propertyId: Int, areaId: Int = 0): CarPropertyValue<T>? {
        return try {
            carPropertyManager?.getProperty<T>(propertyId, areaId)
        } catch (_: Throwable) {
            null
        }
    }
    fun getIntProperty(propertyId: Int, areaId: Int = 0): Int {
        val manager = carPropertyManager ?: throw IllegalStateException("CarPropertyManager unavailable")
        return manager.getIntProperty(propertyId, areaId)
    }
    fun getIntArrayProperty(propertyId: Int, areaId: Int = 0): IntArray {
        val manager = carPropertyManager ?: return intArrayOf()
        return manager.getIntArrayProperty(propertyId, areaId)
    }
    fun getFloatProperty(propertyId: Int, areaId: Int = 0): Float {
        val manager = carPropertyManager ?: return NaN
        return try {
            manager.getFloatProperty(propertyId, areaId)
        } catch (e: Throwable) {
            statusDict[propertyId] = e.message.toString()
            NaN // propertyId.toFloat()
        }
    }
    fun getBooleanProperty(propertyId: Int, areaId: Int = 0): Boolean {
        val manager = carPropertyManager ?: return false
        return manager.getBooleanProperty(propertyId, areaId)
    }
    fun getStringProperty(propertyId: Int, areaId: Int = 0): String {
        val manager = carPropertyManager ?: return "carString $propertyId"
        return try {
            manager.getProperty<String>(propertyId, areaId).value as String
        } catch (e: Throwable) {
            statusDict[propertyId] = e.message.toString()
            return "carString $propertyId"
        }
    }

    fun getSpeed(): Float {
        return try {
            getFloatProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED)
        } catch (e: Exception) {
            statusDict[VehiclePropertyIds.PERF_VEHICLE_SPEED] = e.message.toString()
            NaN
        }
    }

    fun getSpeedDisplay(): Float {
        return try {
            getFloatProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY)
        } catch (e: Exception) {
            statusDict[VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY] = e.message.toString()
            NaN
        }
    }

    fun getTemperatureEnv(): Float {
        return getFloatProperty(VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE)
    }

    fun getTemperatureAC(): Float {
        return getFloatProperty(VehiclePropertyIds.HVAC_TEMPERATURE_SET) // HVAC_TEMPERATURE_SET,HVAC_TEMPERATURE_CURRENT always zero
    }


    /**
     * Retrieves the current battery charge of the vehicle in kWh.
     */
    fun getBatteryEnergy(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_BATTERY_LEVEL)/FACTOR_KILO
    }

    /**
     * Retrieves the battery capacity of the vehicle in kWh. - INFO_EV_BATTERY_CAPACITY
     * // EV_CURRENT_BATTERY_CAPACITY   always zero
     * // EV_BATTERY_CAPACITY           always zero
     */
    fun getBatteryCapacitySpec(): Float {
        return getFloatProperty(VehiclePropertyIds.INFO_EV_BATTERY_CAPACITY)/FACTOR_KILO
    }

    /**
     * Retrieves the remaining range of the vehicle in kilometers.
    */
    fun getRange(): Float {
        return getFloatProperty(VehiclePropertyIds.RANGE_REMAINING)/FACTOR_KILO
    }

    fun getIgnitionState(): String {
        return vehicleIgnitionStates[getIntProperty(VehiclePropertyIds.IGNITION_STATE)]?:"Unknown IgnitionState"
    }

    fun getGear(): String {
        return vehicleGearStates[getIntProperty(VehiclePropertyIds.GEAR_SELECTION)]?:"Unknown VehicleGear"
    }

    fun getVehicleState(): String {
        try {

            val info: Array<String> = arrayOf(
                getIgnitionState(),
                getGear(),
            )
            return info.joinToString(separator = " | ")
        }
        catch (e: Exception) {
            return "ErrorVehicleState " + e.message
        }
    }

    fun getTotalDistance(): Float {
        return getFloatProperty(VehiclePropertyIds.PERF_ODOMETER) // PERF_ODOMETER always zero - needs android.car.permission.CAR_MILEAGE?
    }

    private val allKnownStandardPropertyIds: ArraySet<Int> by lazy {
        val ids = ArraySet<Int>()
        try {
            for (field in VehiclePropertyIds::class.java.fields) {
                if (field.type == Int::class.javaPrimitiveType) {
                    ids.add(field.getInt(null))
                }
            }
        } catch (_: Exception) {
        }
        ids
    }

    fun getAllAvailablePropertyConfigs(): List<CarPropertyConfig<*>> {
        val manager = getPropertyManagerOrNull() ?: return emptyList()
        val byId = LinkedHashMap<Int, CarPropertyConfig<*>>()

        // 1. All properties returned by no-arg propertyList (includes OEM/vendor properties)
        try {
            for (cfg in manager.propertyList) {
                byId[cfg.propertyId] = cfg
            }
        } catch (e: Exception) {
            statusDict[0] = e.message.toString()
        }

        // 2. Also query all standard VehiclePropertyIds in case OEM/AAOS omits any from no-arg propertyList
        try {
            if (allKnownStandardPropertyIds.isNotEmpty()) {
                for (cfg in manager.getPropertyList(allKnownStandardPropertyIds)) {
                    byId.putIfAbsent(cfg.propertyId, cfg)
                }
            }
        } catch (_: Exception) {
        }

        return byId.values.toList()
    }

    fun getReadableProperties(disabledKeys: Set<String> = emptySet()): List<ReadableCarProperty> {
        val manager = getPropertyManagerOrNull() ?: return emptyList()
        val configs = getAllAvailablePropertyConfigs()
        val result = mutableListOf<ReadableCarProperty>()

        for (config in configs) {
            val propertyId = config.propertyId
            val propertyName = try {
                VehiclePropertyIds.toString(propertyId)
            } catch (_: Exception) {
                "VHAL_0x${propertyId.toString(16)}"
            }
            val typeName = config.propertyType?.simpleName ?: "Unknown"

            val configAccess = config.access
            val configReadable = configAccess == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ ||
                configAccess == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE

            // On API 33+, access may be specified per AreaIdConfig instead of CarPropertyConfig.getAccess()
            val readableAreaIds = linkedSetOf<Int>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    for (areaCfg in config.areaIdConfigs) {
                        val areaAccess = areaCfg.access
                        val areaReadable = areaAccess == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ ||
                            areaAccess == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE
                        if (areaReadable || configReadable) {
                            readableAreaIds.add(areaCfg.areaId)
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (readableAreaIds.isEmpty() && configReadable) {
                val rawAreas = config.areaIds.takeIf { it.isNotEmpty() } ?: intArrayOf(0)
                rawAreas.forEach { readableAreaIds.add(it) }
            }

            if (readableAreaIds.isEmpty()) continue

            for (areaId in readableAreaIds) {
                val key = "car:$propertyId:$areaId"
                if (key in disabledKeys) {
                    result.add(
                        ReadableCarProperty(
                            propertyId = propertyId,
                            name = propertyName,
                            areaId = areaId,
                            value = "pausiert",
                            typeName = typeName,
                        )
                    )
                    continue
                }
                try {
                    val propertyValue = manager.getProperty<Any>(propertyId, areaId)
                    if (propertyValue != null && propertyValue.value != null) {
                        val formatted = formatPropertyValue(propertyValue.value)
                        val displayVal = if (propertyValue.status == CarPropertyValue.STATUS_AVAILABLE) {
                            formatted
                        } else {
                            "$formatted (status ${propertyValue.status})"
                        }
                        result.add(
                            ReadableCarProperty(
                                propertyId = propertyId,
                                name = propertyName,
                                areaId = areaId,
                                value = displayVal,
                                typeName = typeName,
                            )
                        )
                    }
                } catch (_: Exception) {
                    // Property requires an ungranted permission or is currently unavailable
                }
            }
        }

        return result.sortedWith(compareBy<ReadableCarProperty> { it.name }.thenBy { it.areaId })
    }

    fun formatPropertyValue(value: Any?): String {
        return when (value) {
            null -> "null"
            is IntArray -> value.joinToString(prefix = "[", postfix = "]")
            is FloatArray -> value.joinToString(prefix = "[", postfix = "]")
            is LongArray -> value.joinToString(prefix = "[", postfix = "]")
            is DoubleArray -> value.joinToString(prefix = "[", postfix = "]")
            is ByteArray -> value.joinToString(prefix = "[", postfix = "]")
            is BooleanArray -> value.joinToString(prefix = "[", postfix = "]")
            is Array<*> -> value.joinToString(prefix = "[", postfix = "]")
            else -> value.toString()
        }
    }

    private fun getFuelTypesFromIndices(indices: IntArray): String {

        val result = mutableListOf<String>()
        for (index in indices) {
            if (index in fuelTypes.keys) { // Check if index is valid
                result.add(fuelTypes[index]?:"Unknown FuelType")
            }
        }
        return result.joinToString(separator = ",")
    }

    private val evConnectorTypes = mapOf(
        EvConnectorType.UNKNOWN to "Unknown",
        EvConnectorType.J1772 to "Type 1 (J1772)",
        EvConnectorType.MENNEKES to "Type 2 (Mennekes)",
        EvConnectorType.CHADEMO to "CHAdeMO",
        EvConnectorType.COMBO_1 to "CCS1",
        EvConnectorType.COMBO_2 to "CCS2",
        EvConnectorType.TESLA_ROADSTER to "Tesla Roadster",
        EvConnectorType.TESLA_HPWC to "Tesla HPWC",
        EvConnectorType.TESLA_SUPERCHARGER to "Tesla Supercharger",
        EvConnectorType.GBT to "GB/T AC",
        EvConnectorType.GBT_DC to "GB/T DC",
        EvConnectorType.SCAME to "SCAME",
        EvConnectorType.OTHER to "Other"
    )

    private val fuelTypes = mapOf(
        FuelType.UNKNOWN to "UNKNOWN",
        FuelType.UNLEADED to "UNLEADED",
        FuelType.LEADED to "LEADED",
        FuelType.DIESEL_1 to "DIESEL1",
        FuelType.DIESEL_2 to "DIESEL2",
        FuelType.BIODIESEL to "BIODIESEL",
        FuelType.E85 to "E85",
        FuelType.LPG to "LPG",
        FuelType.CNG to "CNG",
        FuelType.LNG to "LNG",
        FuelType.ELECTRIC to "ELECTRIC",
        FuelType.HYDROGEN to "HYDROGEN",
        FuelType.OTHER to "OTHER"
    )

    private val vehicleIgnitionStates = mapOf(
        VehicleIgnitionState.UNDEFINED to "NONE",
        VehicleIgnitionState.LOCK to "LOCK",
        VehicleIgnitionState.OFF to "OFF",
        VehicleIgnitionState.ACC to "ACC",
        VehicleIgnitionState.ON to "ON",
        VehicleIgnitionState.START to "START"
    )

    private val vehicleGearStates = mapOf(
        VehicleGear.GEAR_UNKNOWN to "unknown",VehicleGear.GEAR_NEUTRAL to "neutral",
        VehicleGear.GEAR_REVERSE to "reverse",
        VehicleGear.GEAR_PARK to "park",
        VehicleGear.GEAR_DRIVE to "drive",
        VehicleGear.GEAR_FIRST to "first",
        VehicleGear.GEAR_SECOND to "second",
        VehicleGear.GEAR_THIRD to "third",
        VehicleGear.GEAR_FOURTH to "fourth",
        VehicleGear.GEAR_FIFTH to "fifth",
        VehicleGear.GEAR_SIXTH to "sixth",
        VehicleGear.GEAR_SEVENTH to "seventh",
        VehicleGear.GEAR_EIGHTH to "eighth",
        VehicleGear.GEAR_NINTH to "ninth",
        /*
        VehicleGear.GEAR_TENTH to "tenth",
        VehicleGear.GEAR_ELEVENTH to "eleventh",
        VehicleGear.GEAR_TWELFTH to "twelfth",
        VehicleGear.GEAR_THIRTEENTH to "thirteenth",
        VehicleGear.GEAR_FOURTEENTH to "fourteenth",
        VehicleGear.GEAR_FIFTEENTH to "fifteenth",
        VehicleGear.GEAR_SIXTEENTH to "sixteenth",
        VehicleGear.GEAR_LOW to "low",
        VehicleGear.GEAR_LOW_2 to "low_2",
        VehicleGear.GEAR_SPORT to "sport",
        VehicleGear.GEAR_MANUAL to "manual"
         */
    )
}
