package de.kernrot.carstats.ui.stats

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter


class StatsViewModel : ViewModel() {

    private val updateDelay: Long = 20

    val `kmh-per-ms` = 3.6
    val `mph-per-ms` = 2.237

    val spinner = "⣾⣽⣻⢿⡿⣟⣯⣷".reversed()

    var lastGet = LocalDateTime.now()

    init {
        val currentTimeUpdateHandler = Handler(Looper.getMainLooper())

        currentTimeUpdateHandler.post(object : Runnable {
            @SuppressLint("MissingPermission")
            override fun run() {
                _updateCounter++
                val now = LocalDateTime.now()
                val timeDiff = Duration.between(lastGet,now).toMillis()
                _timeText.value = arrayOf(
                        "\uD83D\uDD51 ",
                        now.format(DateTimeFormatter.ofPattern("dd.MM.yy")),
                        spinner[(_updateCounter/8)%8],
                        now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                        spinner[(_updateCounter)%8],
                        " %sms (%.0ffps)".format( timeDiff, (1000.0f/timeDiff)))
                    .joinToString(" ")

                try {

                    _carInfoText.value = " \uD83D\uDE97 "+_car.getVehicleInfo()
                    _carStatusText.value = " ➡\uFE0F %s | %.1f km | \uD83C\uDF21 %s".format(_car.getVehicleState(), _car.getTotalDistance(), _car.getTemperature())

                    _chargeText.value = " \uD83D\uDD0B %.1f/%.1f kWh | Lv %.2f kWh | Range %.0f km".format(
                        _car.getBatteryCapacityNow(), _car.getBatteryCapacitySpec(), _car.getBatteryLevel()/1000, _car.getRange()/1000)

                    val speedMetersPerSecond = _car.getSpeed()
                    val speedKilometersPerHour = speedMetersPerSecond * `kmh-per-ms`
                    val speedMilesPerHour = speedMetersPerSecond * `mph-per-ms`
                    _speedText.value = " ⏲\uFE0F %.2f m/s | %.1f km/h | %.1f mph".format(
                        speedMetersPerSecond, speedKilometersPerHour, speedMilesPerHour
                    )

                    _gpsText.value = " \uD83D\uDCE1 %.2f;%.2f (±%.1fm) | %.1f (±%.1f) km/h".format(_gps.latitude, _gps.longitude, _gps.locationAccuracy, _gps.speed*`kmh-per-ms`, _gps.speedAccuracy *`kmh-per-ms` )

                    _leftText.value = "%.1f km/h".format(_car.getSpeed()* `kmh-per-ms`)
                    _rightText.value = "%.1f disp".format(_car.getSpeedDisplay()* `kmh-per-ms`) + "\n" + "%.1f gps".format(_gps.speed*`kmh-per-ms`)
                    //_rightText.value = "%.2f m/s".format(speedMetersPerSecond)
                }
                catch (e: Exception) {
                    _car.errorDict[0] = e.message.toString()
                }


                _errorsText.value = "Errors: \n" +
                        _car.errorDict.entries.joinToString("\n") {
                                (key, value) ->
                            "Car $key: " + value.replace("requires android.car.","")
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

    private val _carInfoText = MutableLiveData<String>().apply {
        value = "_carInfoText"
    }
    val carInfoText: LiveData<String> = _carInfoText

    private val _carStatusText = MutableLiveData<String>().apply {
        value = "_carStatusText"
    }
    val status2Text: LiveData<String> = _carStatusText

    private val _chargeText = MutableLiveData<String>().apply {
        value = "_chargeText"
    }
    val chargeText: LiveData<String> = _chargeText

    private val _speedText = MutableLiveData<String>().apply {
        value = "Speed m/s km/h mph"
    }
    val speedText: LiveData<String> = _speedText

    private val _gpsText = MutableLiveData<String>().apply {
        value = "Gps Location and Speed"
    }
    val gpsText: LiveData<String> = _gpsText

    private val _errorsText = MutableLiveData<String>("Not sure if this is a car. Currently it's not!")
    val text: LiveData<String> = _errorsText

    fun emitCar(car: CarWrapper) {
        _car = car
    }

    fun emitSensors(sensors: SensorWrapper) {
        _sensors = sensors
    }

    fun emitGps(gps: GpsWrapper) {
        _gps = gps
    }

    private lateinit var _car : CarWrapper

    private lateinit var _sensors : SensorWrapper

    private lateinit var _gps : GpsWrapper
}
