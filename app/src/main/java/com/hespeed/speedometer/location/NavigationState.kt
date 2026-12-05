package com.hespeed.speedometer.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LatLon(val latitude: Double, val longitude: Double)

/**
 * Holds the destination the driver set for the straight-line ETA feature (set via a
 * long-press on the live map), so both the map UI and the tracking service's voice
 * announcements can see the same destination without depending on each other directly.
 */
object NavigationState {
    private val _destination = MutableStateFlow<LatLon?>(null)
    val destination: StateFlow<LatLon?> = _destination

    fun setDestination(point: LatLon?) {
        _destination.value = point
    }
}
