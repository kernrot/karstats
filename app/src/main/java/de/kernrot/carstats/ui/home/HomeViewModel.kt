package de.kernrot.carstats.ui.home

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

class HomeViewModel : ViewModel() {

    private val updateDelay: Long = 20

    val `kmh-per-ms` = 3.6
    val `mph-per-ms` = 2.237

    var lastGet = LocalDateTime.now()

    init {
        val currentTimeUpdateHandler = Handler(Looper.getMainLooper())

        currentTimeUpdateHandler.post(object : Runnable {
            override fun run() {

                val now = LocalDateTime.now()
                val timeDiff = Duration.between(lastGet,now)
                _timeText.value = now.toString() + " | get" + (_updateCounter++) + " | " + timeDiff.toMillis() + "ms"
                _text.value = "No Error / Debug"

                try {

                    _status1Text.value = "Status1: " + _car.getStatus() + " 🥰"
                    _status2Text.value = "Status2: " + _car.getTotalDistance() + " km | " + _car.getTemperature() + " °C"
                    _chargeText.value = "Charge " + _car.getBatteryLevel().toString()
                    //_status2Text.value = _car.getVehicleInfo()

                    val speedMetersPerSecond = _car.getSpeed()
                    val speedKilometersPerHour = speedMetersPerSecond * `kmh-per-ms`
                    val speedMilesPerHour = speedMetersPerSecond * `mph-per-ms`
                    _speedText.value = "%.2f m/s | %.1f km/h | %.1f mph".format(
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
        value = getCurrentTime() + " UTC"
    }
    val timeText: LiveData<String> = _timeText

    private val _status1Text = MutableLiveData<String>().apply {
        value = "BB"
    }
    val status1Text: LiveData<String> = _status1Text

    private val _status2Text = MutableLiveData<String>().apply {
        value = "🥰2"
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

    private fun getCurrentTime(): String {
        val currentTime = Date()
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
        return formatter.format(currentTime)
    }
    private val _text = MutableLiveData<String>("Not sure if this is a car. Currently it's not!")
    val text: LiveData<String> = _text

    fun emitCar(car: CarWrapper) {
        if (iscar) return
        _car = car
    }


    private var iscar : Boolean = false
    private lateinit var _car : CarWrapper
}
