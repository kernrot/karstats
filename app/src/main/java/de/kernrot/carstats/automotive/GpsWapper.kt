package de.kernrot.carstats.automotive

import android.location.Location
import android.location.LocationListener


class GpsWrapper constructor() : LocationListener {
    var longitude = 0.0
        get() = field
    var latitude = 0.0
        get() = field
    var speed = 0.0f
        get() = field
    var locationAccuracy = 0.0f
        get() = field
    var speedAccuracy = 0.0f
        get() = field
    init {
        // TODO Auto-generated constructor stub
    }

    override fun onLocationChanged(location: Location) {
        latitude = location.latitude
        longitude = location.longitude
        locationAccuracy = if (location.hasAccuracy()) location.accuracy else -0.0f

        speed = if (location.hasSpeed()) location.speed else -0.0f
        speedAccuracy = if (location.hasSpeed()) location.speedAccuracyMetersPerSecond else -0.0f


    }
}