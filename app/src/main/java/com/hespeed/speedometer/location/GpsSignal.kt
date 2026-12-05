package com.hespeed.speedometer.location

enum class GpsSignal {
    SEARCHING, WEAK, MODERATE, STRONG;

    companion object {
        /** Classify by number of satellites actually used in the current fix. */
        fun fromSatellitesUsed(count: Int): GpsSignal = when {
            count <= 0 -> SEARCHING
            count < 5 -> WEAK
            count < 9 -> MODERATE
            else -> STRONG
        }
    }
}
