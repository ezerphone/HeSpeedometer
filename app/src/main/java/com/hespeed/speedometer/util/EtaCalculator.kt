package com.hespeed.speedometer.util

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Straight-line (great-circle) distance and a simple speed-based ETA to a destination.
 *
 * This is deliberately NOT road-aware routing - the app has no routing backend/API, so a
 * real driving-distance/turn-by-turn ETA isn't available. A straight-line estimate is still
 * genuinely useful context ("roughly how far, roughly how long at this pace") as long as
 * it's presented as an estimate, which the UI/voice strings this feeds into always do.
 */
object EtaCalculator {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun remainingDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaPhi = Math.toRadians(lat2 - lat1)
        val deltaLambda = Math.toRadians(lon2 - lon1)
        val a = sin(deltaPhi / 2) * sin(deltaPhi / 2) +
            cos(phi1) * cos(phi2) * sin(deltaLambda / 2) * sin(deltaLambda / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    /** Seconds remaining at [speedMps], or null if too slow/stopped to give a meaningful ETA. */
    fun etaSeconds(remainingMeters: Double, speedMps: Float): Long? {
        if (speedMps < MIN_SPEED_FOR_ETA_MPS) return null
        return (remainingMeters / speedMps).toLong()
    }

    private const val MIN_SPEED_FOR_ETA_MPS = 1.0f
}
