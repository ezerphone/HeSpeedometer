package com.hespeed.speedometer.navigation

import android.content.Context
import android.location.Location
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * Turn-by-turn guidance, driven by the tracking service's GPS fixes:
 *  - follows the driver along the route and works out the next maneuver and its distance;
 *  - speaks each instruction ahead of time ("In 400 meters, turn right onto Herzl"), again
 *    shortly before it, and at the turn itself;
 *  - recalculates the route when the driver leaves it;
 *  - keeps the remaining time/distance and arrival time up to date, and says the new
 *    arrival time out loud when it shifts by a minute or more;
 *  - announces arrival and ends the navigation.
 */
class NavigationEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    /** (text, urgent) - urgent instructions cut off whatever is being said. */
    private val speak: (String, Boolean) -> Unit
) {
    private val instructions = InstructionBuilder(context)

    private var currentRoute: NavRoute? = null
    private var hintIndex = 0
    private var offRouteFixes = 0
    private var lastRouteRequestAt = 0L
    private var routeRequestInFlight = false
    private var startAnnounced = false
    private val announcedStage = HashMap<Int, Int>()
    private val continueAnnounced = HashSet<Int>()
    private var lastAnnouncedArrival: Long? = null
    private var lastEtaAnnounceAt = 0L
    private var lastRerouteVoiceAt = 0L

    fun reset() {
        currentRoute = null
        hintIndex = 0
        offRouteFixes = 0
        routeRequestInFlight = false
        startAnnounced = false
        announcedStage.clear()
        continueAnnounced.clear()
        lastAnnouncedArrival = null
        lastEtaAnnounceAt = 0L
    }

    private fun voice(text: String, urgent: Boolean) {
        if (prefs.navVoiceGuidanceEnabled) speak(text, urgent)
    }

    fun onLocation(location: Location, speedMps: Float) {
        val state = NavigationState.state.value
        if (state.phase != NavPhase.NAVIGATING) {
            if (currentRoute != null || startAnnounced) reset()
            return
        }
        val destination = state.destination ?: return
        val now = System.currentTimeMillis()

        val straightToDestination = GeoMath.distance(location.latitude, location.longitude, destination.latitude, destination.longitude)
        if (straightToDestination < ARRIVAL_RADIUS_M) {
            arrive()
            return
        }

        val route = state.route
        if (route == null) {
            if (!routeRequestInFlight && now - lastRouteRequestAt > RETRY_INTERVAL_MS) requestRoute(location, destination, reroute = false)
            return
        }
        if (route !== currentRoute) {
            currentRoute = route
            hintIndex = 0
            offRouteFixes = 0
            announcedStage.clear()
            continueAnnounced.clear()
        }

        val match = RouteMatcher.match(route, location.latitude, location.longitude, hintIndex)
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else 20.0
        val offThreshold = (accuracy * 1.5).coerceIn(45.0, 120.0)
        if (match.offRouteMeters > offThreshold) {
            offRouteFixes++
            if (offRouteFixes >= OFF_ROUTE_FIXES_TO_REROUTE && !routeRequestInFlight && now - lastRouteRequestAt > RETRY_INTERVAL_MS) {
                requestRoute(location, destination, reroute = true)
            }
            return
        }
        offRouteFixes = 0
        hintIndex = match.segmentIndex
        val along = match.alongMeters

        val steps = route.steps
        var nextIdx = steps.size - 1
        for (i in 1 until steps.size) {
            if (steps[i].startAlong > along + 3.0) {
                nextIdx = i
                break
            }
        }
        val currentIdx = (nextIdx - 1).coerceAtLeast(0)
        val nextStep = steps[nextIdx]
        val distToManeuver = (nextStep.startAlong - along).coerceAtLeast(0.0)
        val remainingMeters = (route.lengthMeters - along).coerceAtLeast(0.0)

        if (remainingMeters < ARRIVAL_ALONG_M && straightToDestination < ARRIVAL_RADIUS_M * 2) {
            arrive()
            return
        }

        // Remaining time from the router's per-maneuver durations, prorating the current one.
        val current = steps[currentIdx]
        val currentLen = (nextStep.startAlong - current.startAlong).coerceAtLeast(1.0)
        val fractionLeft = (distToManeuver / currentLen).coerceIn(0.0, 1.0)
        var remainingSeconds = if (nextIdx == currentIdx) 0.0 else fractionLeft * current.durationSeconds
        for (i in nextIdx until steps.size) remainingSeconds += steps[i].durationSeconds
        val arrival = now + (remainingSeconds * 1000).toLong()

        NavigationState.update {
            it.copy(
                progress = NavProgress(nextIdx, distToManeuver, remainingMeters, remainingSeconds, arrival),
                rerouting = false
            )
        }

        val v = max(speedMps.toDouble(), 8.0)
        val farDist = (v * 30).coerceIn(300.0, 1500.0)
        val nearDist = (v * 9).coerceIn(60.0, 400.0)
        val nowDist = (v * 3).coerceIn(20.0, 80.0)

        if (!startAnnounced) {
            startAnnounced = true
            lastAnnouncedArrival = arrival
            lastEtaAnnounceAt = now
            val first = if (distToManeuver <= nearDist) {
                announcedStage[nextIdx] = 2
                instructions.inDistance(distToManeuver, nextStep)
            } else {
                announcedStage[nextIdx] = 1
                if (distToManeuver > farDist) {
                    context.getString(R.string.nav_continue_for, instructions.spokenDistance(distToManeuver))
                } else {
                    instructions.inDistance(distToManeuver, nextStep)
                }
            }
            voice(context.getString(R.string.nav_start, instructions.clockTime(arrival)) + " " + first, true)
            return
        }

        val stage = announcedStage[nextIdx] ?: 0
        var spokeManeuver = false
        if (nextStep.type != "arrive" && distToManeuver <= nowDist && stage < 3) {
            announcedStage[nextIdx] = 3
            voice(instructions.action(nextStep), true)
            spokeManeuver = true
        } else if (distToManeuver <= nearDist && distToManeuver > nowDist && stage < 2) {
            announcedStage[nextIdx] = 2
            voice(instructions.inDistance(distToManeuver, nextStep), true)
            spokeManeuver = true
        } else if (distToManeuver <= farDist && distToManeuver > nearDist + 100 && stage < 1) {
            announcedStage[nextIdx] = 1
            voice(instructions.inDistance(distToManeuver, nextStep), false)
            spokeManeuver = true
        } else if (distToManeuver > farDist + 500 && currentIdx !in continueAnnounced &&
            along - current.startAlong in 20.0..250.0
        ) {
            // Just turned onto a long stretch: tell the driver how long it lasts.
            continueAnnounced += currentIdx
            voice(context.getString(R.string.nav_continue_for, instructions.spokenDistance(distToManeuver)), false)
            spokeManeuver = true
        }

        // Arrival-time updates: whenever the estimate moves by a minute or more.
        val last = lastAnnouncedArrival
        if (last != null && !spokeManeuver && prefs.etaNavigationEnabled &&
            abs(arrival - last) >= ETA_CHANGE_MS && now - lastEtaAnnounceAt >= ETA_MIN_INTERVAL_MS &&
            distToManeuver > nearDist
        ) {
            lastAnnouncedArrival = arrival
            lastEtaAnnounceAt = now
            voice(context.getString(R.string.nav_eta_changed, instructions.clockTime(arrival)), false)
        }
    }

    private fun requestRoute(location: Location, destination: Place, reroute: Boolean) {
        routeRequestInFlight = true
        lastRouteRequestAt = System.currentTimeMillis()
        if (reroute) {
            NavigationState.update { it.copy(rerouting = true) }
            if (lastRouteRequestAt - lastRerouteVoiceAt > 60_000L) {
                lastRerouteVoiceAt = lastRouteRequestAt
                voice(context.getString(R.string.nav_rerouting), true)
            }
        } else {
            NavigationState.update { it.copy(routeLoading = true) }
        }
        val heading = if (location.hasBearing() && location.hasSpeed() && location.speed > 3f) location.bearing else null
        scope.launch {
            val route = RouteClient.fetchRoute(location.latitude, location.longitude, destination.latitude, destination.longitude, heading)
            routeRequestInFlight = false
            val current = NavigationState.state.value
            val currentDest = current.destination
            val stillSame = current.phase == NavPhase.NAVIGATING && currentDest != null &&
                currentDest.latitude == destination.latitude && currentDest.longitude == destination.longitude
            if (!stillSame) return@launch
            if (route != null) {
                // A fresh route counts as a fresh start for the "already announced" bookkeeping,
                // but keep the arrival-time baseline so a reroute's new ETA gets announced.
                NavigationState.update { it.copy(route = route, routeLoading = false, routeFailed = false, rerouting = false) }
                if (!reroute) startAnnounced = false
                offRouteFixes = 0
            } else {
                NavigationState.update { it.copy(routeLoading = false, routeFailed = it.route == null, rerouting = false) }
                if (!reroute) voice(context.getString(R.string.nav_route_failed_voice), false)
            }
        }
    }

    private fun arrive() {
        voice(context.getString(R.string.nav_arrive), true)
        NavigationState.clear()
        reset()
    }

    private companion object {
        const val ARRIVAL_RADIUS_M = 30.0
        const val ARRIVAL_ALONG_M = 25.0
        const val OFF_ROUTE_FIXES_TO_REROUTE = 3
        const val RETRY_INTERVAL_MS = 12_000L
        const val ETA_CHANGE_MS = 60_000L
        const val ETA_MIN_INTERVAL_MS = 60_000L
    }
}
