package com.hespeed.speedometer.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** A place the user picked as a destination (from search results or a long-press). */
data class Place(
    val title: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double
)

/** One maneuver of a road route, as returned by the routing server (OSRM format). */
data class RouteStep(
    val type: String,
    val modifier: String?,
    val exit: Int?,
    val name: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val maneuverLat: Double,
    val maneuverLon: Double,
    /** Distance along the route polyline (meters from the start) where this maneuver is. */
    val startAlong: Double
)

/** A full driving route: the road geometry plus the list of maneuvers along it. */
class NavRoute(
    val latitudes: DoubleArray,
    val longitudes: DoubleArray,
    /** Meters along the route at each polyline vertex; same length as latitudes. */
    val cumulative: DoubleArray,
    val steps: List<RouteStep>,
    val durationSeconds: Double
) {
    val size: Int get() = latitudes.size
    val lengthMeters: Double get() = if (cumulative.isEmpty()) 0.0 else cumulative[cumulative.size - 1]
}

/** Live progress along the active route, recomputed on every GPS fix. */
data class NavProgress(
    /** Index into [NavRoute.steps] of the next maneuver to perform. */
    val nextStepIndex: Int,
    val distanceToManeuverMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val arrivalTimeMillis: Long
)

enum class NavPhase { IDLE, PREVIEW, NAVIGATING }

data class NavUiState(
    val phase: NavPhase = NavPhase.IDLE,
    val destination: Place? = null,
    val route: NavRoute? = null,
    val routeLoading: Boolean = false,
    val routeFailed: Boolean = false,
    val progress: NavProgress? = null,
    val rerouting: Boolean = false
)

/**
 * Process-wide navigation state shared by the map screen (which lets the user pick a
 * destination and shows the guidance) and the tracking service (which follows the GPS,
 * speaks the instructions and recomputes the route when the driver leaves it).
 */
object NavigationState {
    private val _state = MutableStateFlow(NavUiState())
    val state: StateFlow<NavUiState> = _state

    fun update(transform: (NavUiState) -> NavUiState) {
        _state.update(transform)
    }

    fun clear() {
        _state.value = NavUiState()
    }
}
