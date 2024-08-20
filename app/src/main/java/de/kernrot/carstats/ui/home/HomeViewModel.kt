package de.kernrot.carstats.ui.home

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class HomeViewModel : ViewModel() {

    private val updateDelay: Long = 20

    val `kmh-per-ms` = 3.6
    val `mph-per-ms` = 2.237

    val spinner = "⣾⣽⣻⢿⡿⣟⣯⣷"

    var lastGet = LocalDateTime.now()

    init {
        val currentTimeUpdateHandler = Handler(Looper.getMainLooper())

        currentTimeUpdateHandler.post(object : Runnable {
            override fun run() {

                val now = LocalDateTime.now()
                val timeDiff = Duration.between(lastGet,now)
                _timeText.value = now.format(DateTimeFormatter.ofPattern("HH:mm:ss")) +
                    " " +  spinner[(_updateCounter++)%8] + " " + timeDiff.toMillis() + "ms"

                _text.value = "No Error 🥰"

                try {

                    _status1Text.value = " \uD83D\uDE97 "+_car.getVehicleInfo()
                    _status2Text.value = " ➡\uFE0F %.1f km | \uD83C\uDF21 %s".format(_car.getTotalDistance(), _car.getTemperature())

                    _chargeText.value = " \uD83D\uDD0B Cap %.1f | Lv %.1f | %.1f km".format(
                        _car.getBatteryCapacity(), _car.getBatteryLevel(), _car.getRange())

                    val speedMetersPerSecond = _car.getSpeed()
                    val speedKilometersPerHour = speedMetersPerSecond * `kmh-per-ms`
                    val speedMilesPerHour = speedMetersPerSecond * `mph-per-ms`
                    _speedText.value = " ⏲\uFE0F %.2f m/s | %.1f km/h | %.1f mph".format(
                        speedMetersPerSecond, speedKilometersPerHour, speedMilesPerHour
                    )

                    _leftText.value = "%.1f km/h".format(_car.getSpeed()* `kmh-per-ms`)
                    _rightText.value = "%.1f km/h".format(_car.getSpeedDisplay()* `kmh-per-ms`)
                    //_rightText.value = "%.2f m/s".format(speedMetersPerSecond)
                }
                catch (e: Exception) {
                    _text.value = e.toString()
                }
                lastGet = LocalDateTime.now()
                currentTimeUpdateHandler.postDelayed(this, updateDelay)
            }
        })
    }

    private var _updateCounter = 0

    private val _leftText = MutableLiveData<String>().apply {
        value = "0 km/h"
    }
    val leftText: LiveData<String> = _leftText

    private val _rightText = MutableLiveData<String>().apply {
        value = "0 m/s"
    }
    val rightText: LiveData<String> = _rightText

    private val _timeText = MutableLiveData<String>().apply {
        value = "_timeText"
    }
    val timeText: LiveData<String> = _timeText

    private val _status1Text = MutableLiveData<String>().apply {
        value = "_status1Text"
    }
    val status1Text: LiveData<String> = _status1Text

    private val _status2Text = MutableLiveData<String>().apply {
        value = "_status2Text"
    }
    val status2Text: LiveData<String> = _status2Text

    private val _chargeText = MutableLiveData<String>().apply {
        value = "SOC Battery"
    }
    val chargeText: LiveData<String> = _chargeText

    private val _speedText = MutableLiveData<String>().apply {
        value = "Speed m/s km/h mph"
    }
    val speedText: LiveData<String> = _speedText

    private val _text = MutableLiveData<String>("Not sure if this is a car. Currently it's not!")
    val text: LiveData<String> = _text

    fun emitCar(car: CarWrapper) {
        _car = car
    }

    fun emitSensors(sensors: SensorWrapper) {
        _sensors = sensors
    }

    private lateinit var _car : CarWrapper

    private lateinit var _sensors : SensorWrapper
}
