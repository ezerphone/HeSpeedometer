package com.hespeed.speedometer.data

import com.hespeed.speedometer.R

enum class VehicleType(val labelRes: Int, val iconRes: Int) {
    CAR(R.string.vehicle_car, R.drawable.ic_car),
    MOTORCYCLE(R.string.vehicle_motorcycle, R.drawable.ic_motorcycle),
    BICYCLE(R.string.vehicle_bicycle, R.drawable.ic_bicycle),
    WALKING(R.string.vehicle_walking, R.drawable.ic_walk);

    companion object {
        fun fromOrdinalSafe(i: Int): VehicleType = values().getOrElse(i) { CAR }
    }
}
