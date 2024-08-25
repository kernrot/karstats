package de.kernrot.carstats.automotive

import android.car.Car
import android.car.FuelType
import android.car.VehicleGear
import android.car.VehicleIgnitionState
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import kotlin.Float.Companion.NaN

class CarWrapper(context: Context) {

    companion object {
        private lateinit var car: Car
        private lateinit var carPropertyManager: CarPropertyManager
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
        carPackageVer = p.versionName

        carPackageInstallUuid = context.getSharedPreferences("CarStats", Context.MODE_PRIVATE).getString("uuid","unknown Uuid")?:"unknown Uuid";
        carUserPlate = context.getSharedPreferences("CarStats", Context.MODE_PRIVATE).getString("plate", carPackageInstallUuid.reversed().take(12).reversed())?:"unknown Plate";

        car = Car.createCar(context)
        carPropertyManager = car.getCarManager(Car.PROPERTY_SERVICE) as CarPropertyManager
    }

    fun <T>getProperty(propertyId: Int, areaId: Int = 0): CarPropertyValue<T>? {
        return carPropertyManager.getProperty<T>(propertyId, areaId)
    }
    fun getIntProperty(propertyId: Int, areaId: Int = 0): Int {
        return carPropertyManager.getIntProperty(propertyId, areaId)
    }
    fun getIntArrayProperty(propertyId: Int, areaId: Int = 0): IntArray {
        return carPropertyManager.getIntArrayProperty(propertyId, areaId)
    }
    fun getFloatProperty(propertyId: Int, areaId: Int = 0): Float {
        return try {
            carPropertyManager.getFloatProperty(propertyId, areaId)
        } catch  (e: Exception) {
            statusDict[propertyId] = e.message.toString()
            NaN // propertyId.toFloat()
        }
    }
    fun getBooleanProperty(propertyId: Int, areaId: Int = 0): Boolean {
        return carPropertyManager.getBooleanProperty(propertyId, areaId)
    }
    fun getStringProperty(propertyId: Int, areaId: Int = 0): String {
        return try {
            carPropertyManager.getProperty<String>(propertyId, areaId).value as String
        } catch (e: Exception) {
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

    fun getBatteryEnergy(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_BATTERY_LEVEL)
    }

    fun getBatteryCapacitySpec(): Float { // nominal battery capacity from when the vehicle was new
        return getFloatProperty(VehiclePropertyIds.INFO_EV_BATTERY_CAPACITY)/1000 // EV_BATTERY_CAPACITY always zero
    }

    fun getBatteryCapacityNow(): Float { // captures the real-time battery capacity taking into account factors such as battery aging and temperature dependency
        return getFloatProperty(VehiclePropertyIds.EV_CURRENT_BATTERY_CAPACITY)/1000 // EV_CURRENT_BATTERY_CAPACITY always zero
    }

    fun getBatteryCharge(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_BATTERY_INSTANTANEOUS_CHARGE_RATE) // EV_BATTERY_CAPACITY always zero
    }

    fun getRange(): Float {
        return getFloatProperty(VehiclePropertyIds.RANGE_REMAINING)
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

    private fun getFuelTypesFromIndices(indices: IntArray): String {

        val result = mutableListOf<String>()
        for (index in indices) {
            if (index in fuelTypes.keys) { // Check if index is valid
                result.add(fuelTypes[index]?:"Unknown FuelType")
            }
        }
        return result.joinToString(separator = ",")
    }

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

    val vehicleGearStates = mapOf(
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
