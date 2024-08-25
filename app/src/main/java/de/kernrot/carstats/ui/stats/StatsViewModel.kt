package de.kernrot.carstats.ui.stats

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter


class StatsViewModel : ViewModel() {

    private val updateDelay: Long = 20
    private val uploadDelay: Long = 1000

    val `kmh-per-ms` = 3.6f
    val `mph-per-ms` = 2.237f

    val spinner = "⣾⣽⣻⢿⡿⣟⣯⣷".reversed()

    var lastGet = LocalDateTime.now()

    init {
        val carDataUpdateHandler = Handler(Looper.getMainLooper())
        carDataUpdateHandler.post(object : Runnable {
            override fun run() {
                _updateCounter++
                val now = LocalDateTime.now()
                val timeDiff = Duration.between(lastGet,now).toMillis()
                _timeText.value = " \uD83D\uDD51 " + arrayOf(
                        now.format(DateTimeFormatter.ofPattern("dd.MM.yy")),
                        //spinner[(_updateCounter/8)%8],
                        now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                        //spinner[(_updateCounter)%8],
                        //" %sms (%.0ffps)".format( timeDiff, (1000.0f/timeDiff))
                ).joinToString(" | ")

                try {

                    _carInfoText.value = " \uD83D\uDE97 "+_car.getVehicleInfo()+ " | " + _car.getVehicleState()
                    _carStatusText.value = " \uD83C\uDF21 %.1f°C".format(_car.getTemperatureEnv())

                    _chargeText.value = " \uD83D\uDD0B %.1f/%.1f kWh (%.1f%%) | Range %.0f km".format(
                        (_car.getBatteryEnergy()/1000), _car.getBatteryCapacitySpec(), (_car.getBatteryEnergy()/(_car.getBatteryCapacitySpec()*10)), _car.getRange()/1000)

                    val speedMetersPerSecond = _car.getSpeed()
                    val speedKilometersPerHour = speedMetersPerSecond * `kmh-per-ms`
                    val speedMilesPerHour = speedMetersPerSecond * `mph-per-ms`
                    _speedText.value = " ⏲\uFE0F %.2f m/s | %.1f km/h | %.1f mph".format(
                        speedMetersPerSecond, speedKilometersPerHour, speedMilesPerHour
                    )

                    _gpsText.value = " \uD83D\uDCE1 %.2f;%.2f (±%.1fm) | %.1f (±%.1f) km/h".format(_gps.latitude, _gps.longitude, _gps.locationAccuracy, _gps.speed*`kmh-per-ms`, _gps.speedAccuracy *`kmh-per-ms` )

                    _leftText.value = "%.1f km/h".format(_car.getSpeed()* `kmh-per-ms`)
                    _rightText.value = "%.1f km/h".format(_gps.speed*`kmh-per-ms`)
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
                carDataUpdateHandler.postDelayed(this, updateDelay)
            }
        })

        val carDataWebReportHandler = Handler(Looper.getMainLooper())
        carDataWebReportHandler.post(object : Runnable {
            override fun run() {

                val statsUrl = "https://data.bbbeton.de/api/carstats/test"

                val statsData = JSONObject(
                    mutableMapOf(
                        "speed" to "%.1f".format((_car.getSpeed() * `kmh-per-ms`)),
                        "battery" to "%.2f".format(_car.getBatteryEnergy() / 1000f),
                        "soc" to "%.2f".format(_car.getBatteryEnergy() / (_car.getBatteryCapacitySpec() * 10f)),
                        "range" to "%.2f".format(_car.getRange() / 1000f),
                        "temperature" to "%.1f".format(_car.getTemperatureEnv()),
                        "gps-lat" to "%.1f".format(_gps.latitude),
                        "gps-long" to "%.6f".format(_gps.longitude),
                        "gps-speed" to "%.6f".format(_gps.speed),
                ) as Map<String, String>)


                statsData.put("car-android-id", _car.carAndroidId)
                statsData.put("car-package-name", _car.carPackageName)
                statsData.put("car-package-version", _car.carPackageVer)

                statsData.put("car-info-make", _car.carInfoMake)
                statsData.put("car-info-model", _car.carInfoModel)
                statsData.put("car-info-year", _car.carInfoMYear)


                Thread(Runnable {
                    try {
                        StatsWebReporter.sendStats(statsUrl, statsData.toString(4))
                    } catch (e: Exception) {
                        _car.errorDict[1] = e.message.toString()
                    }
                }).start()

                carDataWebReportHandler.postDelayed(this, uploadDelay)
            }})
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
