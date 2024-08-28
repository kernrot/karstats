package de.kernrot.carstats.automotive

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.appcompat.app.AppCompatActivity.LOCATION_SERVICE
import androidx.core.app.ActivityCompat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId


class GpsWrapper(context: Context) : LocationListener {
    var longitude = 0.0
        get() = field
    var latitude = 0.0
        get() = field
    var altitude = 0.0
        get() = field
    var speed = 0.0f
        get() = field
    var locationAccuracy = 0.0f
        get() = field
    var speedAccuracy = 0.0f
        get() = field

    var time : LocalDateTime = LocalDateTime.MIN
        get() = field

    var changed : LocalDateTime = LocalDateTime.now()
        get() = field

    init {
        initLocationUpdates(context)
    }

    @SuppressLint("MissingPermission")
    private fun initLocationUpdates(context: Context) {
        val locationManager = context.getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 100, 0.1f, this)
    }

    override fun onLocationChanged(location: Location) {
        latitude = location.latitude
        longitude = location.longitude
        altitude = location.altitude

        locationAccuracy = if (location.hasAccuracy()) location.accuracy else 0.0f

        speed = if (location.hasSpeed()) location.speed else 0.0f
        speedAccuracy = if (location.hasSpeed()) location.speedAccuracyMetersPerSecond else 0.0f

        time = Instant.ofEpochMilli(location.time).atZone(ZoneId.systemDefault()).toLocalDateTime()
        changed = LocalDateTime.now()
    }
}