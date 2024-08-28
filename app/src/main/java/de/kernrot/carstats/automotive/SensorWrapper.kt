package de.kernrot.carstats.automotive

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

    lateinit var sensorsList : List<Sensor>

    val sensorsActive = hashMapOf<String, String>()


    var sensorTemperatureAmbient : Float = 0.0f
    var sensorLight : Float = 0.0f

    init {
        sensorsManager = context.getSystemService(SENSOR_SERVICE) as SensorManager

        sensorsList = sensorsManager.getSensorList(Sensor.TYPE_ALL).filter { !it.name.lowercase().contains("uncalibrated") } .sortedBy { it.type }
        sensorsList.forEach { sensor ->
            sensorsManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }

        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_LIGHT), SensorManager.SENSOR_DELAY_NORMAL)
        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_PRESSURE), SensorManager.SENSOR_DELAY_NORMAL)
        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_PROXIMITY), SensorManager.SENSOR_DELAY_NORMAL)
        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_RELATIVE_HUMIDITY), SensorManager.SENSOR_DELAY_NORMAL)
        sensorsManager.registerListener(this, sensorsManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE), SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onSensorChanged(event: SensorEvent?) {

        if (event != null) {
            if (event.sensor.type == Sensor.TYPE_AMBIENT_TEMPERATURE) {
                sensorTemperatureAmbient = event.values[0]
            }
            if (event.sensor.type == Sensor.TYPE_LIGHT) {
                sensorLight = event.values[0]
            }

            if(event.sensor != null) {
                try {
                    var sensorName = "[" + event.sensor.type.toString() + "] " + event.sensor.name
                    var sensorValue =  "[" + event.values.joinToString(";") + "]"
                    sensorsActive[sensorName] = sensorValue

                } catch (e: Exception) {
                    //sensorsActive[event.sensor.name] = e.message.toString()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // "Not yet implemented"
    }
}