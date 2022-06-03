package com.example.carimportsdemo.automotive

import android.car.Car
import android.car.hardware.property.CarPropertyManager
import android.content.Context

class CarHelper(context: Context) {
    init {
        car = Car.createCar(context)
        carPropertyManager = car.getCarManager(Car.PROPERTY_SERVICE) as CarPropertyManager
    }

    companion object {
        private lateinit var car: Car
        private lateinit var carPropertyManager: CarPropertyManager
    }
}
