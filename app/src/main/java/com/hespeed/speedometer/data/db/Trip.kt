package com.hespeed.speedometer.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trips")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long,
    val distanceMeters: Double,
    val avgSpeedMps: Float,
    val maxSpeedMps: Float,
    val vehicleType: Int
)
