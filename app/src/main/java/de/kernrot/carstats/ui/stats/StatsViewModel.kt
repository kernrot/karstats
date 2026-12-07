package de.kernrot.carstats.ui.stats

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.AppPreferences
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val KMH_PER_MS = 3.6f
private const val MPH_PER_MS = 2.2369363f

class StatsViewModel : ViewModel() {

    private val updateDelay: Long = 20
    private var _updateCounter = 0

    private val uploadDelay: Long = 500
    private val uploadFullEvery: Int = 20

    private var _uploadCounter = 0

    val spinner8Bits = "⣷⣯⣟⡿⢿⣻⣽⣾"
    val spinner192Bits = "⡀⡁⡂⡃⡄⡅⡆⡇⡈⡉⡊⡋⡌⡍⡎⡏⡐⡑⡒⡓⡔⡕⡖⡗⡘⡙⡚⡛⡜⡝⡞⡟⡠⡡⡢⡣⡤⡥⡦⡧⡨⡩⡪⡫⡬⡭⡮⡯⡰⡱⡲⡳⡴⡵⡶⡷⡸⡹⡺⡻⡼⡽⡾⡿⢀⢁⢂⢃⢄⢅⢆⢇⢈⢉⢊⢋⢌⢍⢎⢏⢐⢑⢒⢓⢔⢕⢖⢗⢘⢙⢚⢛⢜⢝⢞⢟⢠⢡⢢⢣⢤⢥⢦⢧⢨⢩⢪⢫⢬⢭⢮⢯⢰⢱⢲⢳⢴⢵⢶⢷⢸⢹⢺⢻⢼⢽⢾⢿⣀⣁⣂⣃⣄⣅⣆⣇⣈⣉⣊⣋⣌⣍⣎⣏⣐⣑⣒⣓⣔⣕⣖⣗⣘⣙⣚⣛⣜⣝⣞⣟⣠⣡⣢⣣⣤⣥⣦⣧⣨⣩⣪⣫⣬⣭⣮⣯⣰⣱⣲⣳⣴⣵⣶⣷⣸⣹⣺⣻⣼⣽⣾⣿"
    val spinner4Clock = "◴◷◶◵"
    val spinner12Wave = "▁▃▄▅▆▇█▇▆▅▄▃"
    val spinner12Lvl = "▉▊▋▌▍▎▏▎▍▌▋▊▉"

    var lastGet = LocalDateTime.now()

    private val webReport = Handler(Looper.getMainLooper())

    private lateinit var webReportThread : Thread

    init {
        val carDataUpdateHandler = Handler(Looper.getMainLooper())
        carDataUpdateHandler.post(object : Runnable {
            override fun run() {
                _updateCounter++
                val now = LocalDateTime.now()
                val timeDiff = Duration.between(lastGet,now).toMillis()
                _timeText.value = " \uD83D\uDD51 " + arrayOf(
                    now.format(DateTimeFormatter.ofPattern("dd.MM.yy")),
                    now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                ).joinToString(" | ") +
                        "\uD83C\uDF21%.1f°C".format(_car.getTemperatureEnv())

                try {

                    _carInfoText.value = " \uD83D\uDE97 "+_car.getVehicleInfo()+ " | " + _car.getVehicleState()
                    _carStatusText.value = " ☕ " + _car.carPackageName + " | " + _car.carPackageVer // version and test for now further use tbd.

                    _chargeText.value = " \uD83D\uDD0B %.1f/%.1f kWh (%.2f %%) | Range %.0f km".format(
                        _car.getBatteryEnergy(), _car.getBatteryCapacitySpec(), (_car.getBatteryEnergy()/(_car.getBatteryCapacitySpec()))*100, _car.getRange())

                    val speedMetersPerSecond = _car.getSpeed()
                    val speedKilometersPerHour = speedMetersPerSecond * KMH_PER_MS
                    val speedMilesPerHour = speedMetersPerSecond * MPH_PER_MS
                    _speedText.value = " ⏲\uFE0F %.2f m/s | %.1f km/h | %.1f mph".format(
                        speedMetersPerSecond, speedKilometersPerHour, speedMilesPerHour
                    )

                    _gpsText.value = " \uD83D\uDCE1 %.2f;%.2f (±%.1fm) | %.1f m (alt) | %.1f (±%.1f) km/h | %s"
                        .format(_gps.latitude, _gps.longitude, _gps.locationAccuracy, _gps.altitude,
                                _gps.speed*KMH_PER_MS, _gps.speedAccuracy *KMH_PER_MS,
                                _gps.time.format(DateTimeFormatter.ofPattern("HH:mm:ss")))

                    _leftText.value = "%.1f km/h".format(_car.getSpeed()* KMH_PER_MS)

                    if(Duration.between(_gps.changed,now).toMillis() < 1000)
                        _rightText.value = "%.1f km/h".format(_gps.speed*KMH_PER_MS)
                    else
                        _rightText.value = "-.- km/h"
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
                            (key, value) -> "[$key] " + value.replace("requires android.car.","")
                        }



                lastGet = LocalDateTime.now()
                carDataUpdateHandler.postDelayed(this, updateDelay)
            }
        })

        webReport.post(object : Runnable {
            override fun run() {

                val statsUrl = endpointUrlProvider()
                val statsFull = (_uploadCounter%uploadFullEvery)!=0 // interval of short and long status reports

                if (statsUrl.isBlank()) {
                    _car.statusDict[2] = "webReport disabled (empty URL)"
                    webReport.postDelayed(this, uploadDelay)
                    return
                }

                val statsData = createStatsData(_car, _sensors, _gps, statsFull)

                if(::webReportThread.isInitialized && webReportThread.isAlive) {
                    _car.statusDict[2] = "webReportCall waiting"
                    // wait for next call
                    //webReportThread.interrupt()
                }
                else {
                    _car.statusDict[2] = "webReportCall running"
                    webReportThread = Thread {

                        try {
                            val result =  StatsWebReporter.sendStats(statsUrl, statsData.toString())
                            if(statsFull)
                                _car.statusDict[3] = "webReport Fast $result"
                            else
                                _car.statusDict[3] = "webReport Full $result"
                        } catch (e: Exception) {
                            _car.statusDict[4] = "webReport Error " + e.message.toString()
                        }

                    }
                    webReportThread.start()
                }
                _uploadCounter++
                webReport.postDelayed(this, uploadDelay)
            }})
    }

    // Function to create the stats data JSON object
    fun createStatsData(car: CarWrapper, sensors: SensorWrapper, gps: GpsWrapper, fast:Boolean = false): JSONObject {
        val statsData = JSONObject()

        statsData.put("carUserPlate", car.carUserPlate)
        statsData.put("carPackageInstallUuid", car.carPackageInstallUuid)
        statsData.put("speed", round(car.getSpeed() * KMH_PER_MS, 1))
        statsData.put("gpsSpeed", round(gps.speed, 1))
        statsData.put("gpsSpeedAccuracy", round(gps.speedAccuracy, 1))

        if(!fast) {
            // CarInfo
            statsData.put("battery", round(car.getBatteryEnergy(), 1))
            statsData.put("soc", round(car.getBatteryEnergy() / (car.getBatteryCapacitySpec()*100),1))
            statsData.put("range", round(car.getRange(), 1))
            statsData.put("temperature", round(car.getTemperatureEnv(), 1))

            // Sensor data
            statsData.put("sensorAmbient", round(sensors.sensorTemperatureAmbient, 1))
            statsData.put("sensorLight", round(sensors.sensorLight, 0))

            // Car package information
            statsData.put("carPackageName", car.carPackageName)
            statsData.put("carPackageVersion", car.carPackageVer)

            // Car information
            statsData.put("carMake", car.carInfoMake)
            statsData.put("carModel", car.carInfoModel)
            statsData.put("carYear", car.carInfoMYear)

            // GPS data
            if(gps.locationAccuracy < 5) {
                statsData.put("gpsLat", round(gps.latitude.toFloat(), 6))
                statsData.put("gpsLong", round(gps.longitude.toFloat(), 6))
                statsData.put("gpsAlt", round(gps.altitude.toFloat(), 2))
                statsData.put("gpsLocationAccuracy", round(gps.locationAccuracy, 6))
            }

            statsData.put("sensors-active", _sensors.sensorsActive.entries
                .joinToString("\n",) { "["+it.key+"] "+it.value })
            statsData.put("sensors", _sensors.sensorsList
                .joinToString("\n",) { "["+it.type+"] "+it.vendor+" | "+ it.name })
        }

        return statsData
    }

    // Helper function for rounding
    private fun round(value: Float, decimals: Int): Double {
        var multiplier = 1.0
        repeat(decimals) { multiplier *= 10 }
        return kotlin.math.round(value * multiplier) / multiplier
    }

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

    private lateinit var _car : CarWrapper
    fun emitCar(car: CarWrapper) {
        _car = car
    }

    private lateinit var _sensors : SensorWrapper
    fun emitSensors(sensors: SensorWrapper) {
        _sensors = sensors
    }

    private lateinit var _gps : GpsWrapper
    fun emitGps(gps: GpsWrapper) {
        _gps = gps
    }

    @Volatile
    private var endpointUrlProvider: () -> String = { AppPreferences.DEFAULT_ENDPOINT_URL }
    fun emitEndpointUrlProvider(provider: () -> String) {
        endpointUrlProvider = provider
    }
}
