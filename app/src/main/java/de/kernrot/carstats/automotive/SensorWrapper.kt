package de.kernrot.carstats.automotive

import android.car.hardware.CarPropertyValue
import android.content.Context
import android.content.Context.SENSOR_SERVICE
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

class SensorWrapper(context: Context) : SensorEventListener {

    companion object {
        private lateinit var sensorsManager: SensorManager
    }

    init {
        sensorsManager = context.getSystemService(SENSOR_SERVICE) as SensorManager
        var sensor1 = sensorsManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)

        sensorsManager.registerListener(this, sensor1, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun getTemperature(): Float {
        return 0.0f
    }

    fun <T>getProperty(propertyId: Int, areaId: Int = 0): CarPropertyValue<T>? {
        return null // carPropertyManager.getProperty<T>(propertyId, areaId)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        TODO("Not yet implemented")
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        TODO("Not yet implemented")
    }

}