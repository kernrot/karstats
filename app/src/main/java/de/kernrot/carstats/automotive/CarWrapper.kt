package de.kernrot.carstats.automotive

import android.car.Car
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context

class CarWrapper(context: Context) {

    companion object {
        private lateinit var car: Car
        private lateinit var carPropertyManager: CarPropertyManager
    }

    init {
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
            0.0f
        }
    }
    fun getBooleanProperty(propertyId: Int, areaId: Int = 0): Boolean {
        return carPropertyManager.getBooleanProperty(propertyId, areaId)
    }
    fun getStringProperty(propertyId: Int, areaId: Int = 0): String {
        return try {
            carPropertyManager.getProperty<String>(propertyId, areaId).value as String
        } catch (e: Exception) {
            return e.message + "carProperty getString"
        }
    }

    fun getSpeed(): Float {
        return try {
            getFloatProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED)
        } catch (e: Exception) {
            0.0f
        }
    }

    fun getSpeedDisplay(): Float {
        return try {
            getFloatProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY)
        } catch (e: Exception) {
            0.0f
        }
    }

    fun getTemperature(): String {
        return "%.1f | %.1f".format(getTemperatureEnv(), getTemperatureAC())
    }

    fun getTemperatureEnv(): Float {
        return getFloatProperty(VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE)
    }

    fun getTemperatureAC(): Float {
        return getFloatProperty(VehiclePropertyIds.HVAC_TEMPERATURE_CURRENT)
    }

    fun getBatteryLevel(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_BATTERY_LEVEL)
    }

    fun getBatteryCapacity(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_CURRENT_BATTERY_CAPACITY)
    }

    fun getRange(): Float {
        return getFloatProperty(VehiclePropertyIds.RANGE_REMAINING)
    }

    fun getVehicleInfo(): String {
        try {

            val info: Array<String> = arrayOf(
                getStringProperty(VehiclePropertyIds.INFO_MAKE),
                getStringProperty(VehiclePropertyIds.INFO_MODEL),
                getIntProperty(VehiclePropertyIds.INFO_MODEL_YEAR).toString(),
                getFuelTypesFromIndices(
                    getIntArrayProperty(VehiclePropertyIds.INFO_FUEL_TYPE)
                ).joinToString(separator = ",")
                // getStringProperty(VehiclePropertyIds.INFO_VIN),
            )
            return info.joinToString(separator = " | ")
        }
        catch (e: Exception) {
            return "ErrorVehicleInfo " + e.message
        }
    }

    fun getTotalDistance(): Float {
        return getFloatProperty(VehiclePropertyIds.PERF_ODOMETER)
    }

    private fun getFuelTypesFromIndices(indices: IntArray): List<String> {
        val result = mutableListOf<String>()
        for (index in indices) {
            if (index in fuelTypes.indices) { // Check if index is valid
                result.add(fuelTypes[index])
            }
        }
        return result
    }

    private val fuelTypes = arrayOf(
        "UNKNOWN",
        "UNLEADED",
        "LEADED",
        "DIESEL_1",
        "DIESEL_2",
        "BIODIESEL",
        "E85",
        "LPG",
        "CNG",
        "LNG",
        "ELECTRIC",
        "HYDROGEN",
        "OTHER"
    )
}
