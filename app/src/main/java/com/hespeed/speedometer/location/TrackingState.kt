package com.hespeed.speedometer.location

import com.hespeed.speedometer.data.db.RoutePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class TripRunState { IDLE, RUNNING, PAUSED }

data class SpeedSnapshot(
    val currentSpeedMps: Float = 0f,
    val maxSpeedMps: Float = 0f,
    val distanceMeters: Double = 0.0,
    val elapsedMillis: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val satellitesUsed: Int = 0,
    val gpsSignal: GpsSignal = GpsSignal.SEARCHING,
    val runState: TripRunState = TripRunState.IDLE,
    val vehicleOrdinal: Int = 0
) {
    val avgSpeedMps: Float
        get() = if (elapsedMillis > 0) (distanceMeters / (elapsedMillis / 1000.0)).toFloat() else 0f
}

/**
 * Process-wide holder for the live tracking state. The foreground service publishes to it;
 * the UI, the home-screen widget and the floating window all read from it. Everything here
 * runs in the app's single process, so a plain singleton is enough - no IPC is needed.
 */
object TrackingState {
    private val _snapshot = MutableStateFlow(SpeedSnapshot())
    val snapshot: StateFlow<SpeedSnapshot> = _snapshot

    private val _routeBuffer = mutableListOf<RoutePoint>()
    val routeBuffer: List<RoutePoint> get() = _routeBuffer

    fun update(transform: (SpeedSnapshot) -> SpeedSnapshot) {
        _snapshot.value = transform(_snapshot.value)
    }

    fun appendRoutePoint(point: RoutePoint) {
        _routeBuffer.add(point)
    }

    fun clearRoute() {
        _routeBuffer.clear()
    }

    fun reset() {
        _snapshot.value = SpeedSnapshot()
        clearRoute()
    }
}
