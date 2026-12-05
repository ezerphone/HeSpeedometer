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

    // Deliberately separate from [snapshot]: it must NOT be cleared by reset() when a new
    // trip starts, and it must keep its value across trips (and across app restarts, once
    // seeded from Prefs), unlike the per-trip maxSpeedMps inside SpeedSnapshot.
    private val _allTimeMaxSpeedMps = MutableStateFlow(0f)
    val allTimeMaxSpeedMps: StateFlow<Float> = _allTimeMaxSpeedMps

    private val _routeBuffer = mutableListOf<RoutePoint>()
    val routeBuffer: List<RoutePoint> get() = _routeBuffer

    fun update(transform: (SpeedSnapshot) -> SpeedSnapshot) {
        _snapshot.value = transform(_snapshot.value)
    }

    /** Called once at process start to load the persisted value from [Prefs]. */
    fun seedAllTimeRecord(valueMps: Float) {
        _allTimeMaxSpeedMps.value = valueMps
    }

    /** Returns true if this reading beat the previous all-time record. */
    fun reportSpeedReading(speedMps: Float): Boolean {
        if (speedMps > _allTimeMaxSpeedMps.value) {
            _allTimeMaxSpeedMps.value = speedMps
            return true
        }
        return false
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
