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
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter


class StatsViewModel : ViewModel() {

    private val updateDelay: Long = 20

    private val uploadFastDelay: Long = 500
    private val uploadSlowDelay: Long = 10000

    val `kmh-per-ms` = 3.6f
    val `mph-per-ms` = 2.237f

    val spinner = "⣾⣽⣻⢿⡿⣟⣯⣷".reversed()

    var lastGet = LocalDateTime.now()

    private val webReportSlow = Handler(Looper.getMainLooper())
    private val webReportFast = Handler(Looper.getMainLooper())

    private lateinit var webReportSlowThread : Thread
    private lateinit var webReportFastThread : Thread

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
                    _carStatusText.value = " \uD83C\uDF21 %.1f°C | %.1f°C | %.0f lx".format(_car.getTemperatureEnv(), _sensors.sensorTemperatureAmbient, _sensors.sensorLight)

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
                    _car.statusDict[0] = e.message.toString()
                }


                _errorsText.value =
                        "App: " + _car.carPackageName + " | Version: " + _car.carPackageVer + "\n" +
                        "Uuid: " + _car.carPackageInstallUuid + "\n" +
                        "Plate: " + _car.carUserPlate + "\n" +
                        "Status: \n" +
                        _car.statusDict.entries.joinToString("\n") {
                                (key, value) ->
                            "Car $key: " + value.replace("requires android.car.","")
                        }



                lastGet = LocalDateTime.now()
                carDataUpdateHandler.postDelayed(this, updateDelay)
            }
        })


        webReportSlow.post(object : Runnable {
            override fun run() {

                val statsUrl = "https://data.bbbeton.de/api/carstats/test"

                 fun round(f:Float, decimals:Int) : String {
                     val decimalFormatSymbols = DecimalFormatSymbols.getInstance()
                     decimalFormatSymbols.decimalSeparator = '.'

                     var pattern = "0."
                     for (i in 0 until decimals) {
                         pattern += '0'
                     }

                     return DecimalFormat(pattern, decimalFormatSymbols).format(f)
                 }

                val statsData = JSONObject(
                    mutableMapOf(
                        "speed" to round(_car.getSpeed() * `kmh-per-ms`, 1),
                        "battery" to  round(_car.getBatteryEnergy() / 1000f, 2),
                        "soc" to round(_car.getBatteryEnergy() / (_car.getBatteryCapacitySpec() * 10f),2),
                        "range" to  round(_car.getRange() / 1000f, 2),
                        "temperature" to  round(_car.getTemperatureEnv(), 1),

                        "sensor-ambient" to  round(_sensors.sensorTemperatureAmbient, 1),
                        "sensor-light" to  round(_sensors.sensorLight, 0),

                        "gps-lat" to  round(_gps.latitude.toFloat(), 6),
                        "gps-long" to  round(_gps.longitude.toFloat(), 6),
                        "gps-speed" to  round(_gps.speed, 1),
                ) as Map<String, String>)


                statsData.put("car-package-install-uuid", _car.carPackageInstallUuid)
                statsData.put("car-package-name", _car.carPackageName)
                statsData.put("car-package-version", _car.carPackageVer)

                statsData.put("car-info-make", _car.carInfoMake)
                statsData.put("car-info-model", _car.carInfoModel)
                statsData.put("car-info-year", _car.carInfoMYear)
                statsData.put("car-user-plate", _car.carUserPlate)


                if(::webReportSlowThread.isInitialized && webReportSlowThread.isAlive) {
                    webReportSlowThread.interrupt()
                }
                else {
                    webReportSlowThread = Thread {
                        try {
                            val result = StatsWebReporter.sendStats(statsUrl, statsData.toString(4))
                            _car.statusDict[3] = "webReportSlowThread $result"
                        } catch (e: Exception) {
                            _car.statusDict[3] = "webReportSlowThread " + e.message.toString()
                        }
                    }
                    webReportSlowThread.start()
                }

                webReportSlow.postDelayed(this, uploadSlowDelay)
            }})

        webReportFast.post(object : Runnable {
            override fun run() {

                val statsUrl = "https://data.bbbeton.de/api/carstats/test"

                fun round(f:Float, decimals:Int) : String {
                    val decimalFormatSymbols = DecimalFormatSymbols.getInstance()
                    decimalFormatSymbols.decimalSeparator = '.'

                    var pattern = "0."
                    for (i in 0 until decimals) {
                        pattern += '0'
                    }

                    return DecimalFormat(pattern, decimalFormatSymbols).format(f)
                }

                val statsData = JSONObject(
                    mutableMapOf(
                        "speed" to round(_car.getSpeed() * `kmh-per-ms`, 1),
                        "gps-speed" to  round(_gps.speed, 1),
                    ) as Map<String, String>)


                statsData.put("car-package-install-uuid", _car.carPackageInstallUuid)
                statsData.put("car-user-plate", _car.carUserPlate)

                if(::webReportFastThread.isInitialized && webReportFastThread.isAlive) {
                    webReportFastThread.interrupt()
                }
                else {
                    webReportFastThread = Thread {
                        try {
                            val result = StatsWebReporter.sendStats(statsUrl, statsData.toString(4))
                            _car.statusDict[2] = "webReportFastThread $result"
                        } catch (e: Exception) {
                            _car.statusDict[2] = "webReportFastThread " + e.message.toString()
                        }
                    }
                    webReportFastThread.start()
                }

                webReportSlow.postDelayed(this, uploadFastDelay)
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
