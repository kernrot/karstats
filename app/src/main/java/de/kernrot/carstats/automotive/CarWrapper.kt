package de.kernrot.carstats.automotive

import android.car.Car
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context

class CarWrapper(context: Context) {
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

    fun getTemperature(): Float {
        return getFloatProperty(VehiclePropertyIds.HVAC_TEMPERATURE_CURRENT)
    }

    fun getBatteryLevel(): Float {
        return getFloatProperty(VehiclePropertyIds.EV_BATTERY_LEVEL)
    }

    fun getRange(): Float {
        return getFloatProperty(VehiclePropertyIds.RANGE_REMAINING)
    }

    fun getVehicleInfo(): String {
        val info: Array<String> = arrayOf(
            getStringProperty(VehiclePropertyIds.INFO_MAKE),
            getStringProperty(VehiclePropertyIds.INFO_VIN),
        )
        return info.joinToString(separator = "\n")
    }

    fun getTotalDistance(): Float {
        return getFloatProperty(VehiclePropertyIds.PERF_ODOMETER)
    }


    fun getStatus(): String {
        return "This is a car!"
    }

    companion object {
        private lateinit var car: Car
        private lateinit var carPropertyManager: CarPropertyManager
    }
}
