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

    var sensorTemperatureAmbient : Float = 0.0f
    var sensorLight : Float = 0.0f

    init {
        sensorsManager = context.getSystemService(SENSOR_SERVICE) as SensorManager

        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE), SensorManager.SENSOR_DELAY_NORMAL)
        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_LIGHT), SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onSensorChanged(event: SensorEvent?) {

        if (event != null) {
            if (event.sensor.type == Sensor.TYPE_AMBIENT_TEMPERATURE) {
                sensorTemperatureAmbient = event.values[0]
            }
            if (event.sensor.type == Sensor.TYPE_LIGHT) {
                sensorLight = event.values[0]
            }
        }
    }


    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        val acc = accuracy
    }

}