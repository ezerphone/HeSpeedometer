package com.hespeed.speedometer.navigation

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Great-circle distance in meters. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dPhi = Math.toRadians(lat2 - lat1)
        val dLambda = Math.toRadians(lon2 - lon1)
        val a = sin(dPhi / 2) * sin(dPhi / 2) + cos(phi1) * cos(phi2) * sin(dLambda / 2) * sin(dLambda / 2)
        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Cumulative distance (meters) at every vertex of a polyline. */
    fun cumulative(lats: DoubleArray, lons: DoubleArray): DoubleArray {
        val out = DoubleArray(lats.size)
        for (i in 1 until lats.size) {
            out[i] = out[i - 1] + distance(lats[i - 1], lons[i - 1], lats[i], lons[i])
        }
        return out
    }
}

/** Where the driver is relative to the route: how far along it, and how far off it. */
data class RouteMatch(val segmentIndex: Int, val alongMeters: Double, val offRouteMeters: Double)

object RouteMatcher {

    /**
     * Projects a position onto the route polyline. Searches a window ahead of the previous
     * match first (fast, and avoids snapping to an unrelated part of a route that crosses
     * itself); falls back to the whole route if the window doesn't contain a close match.
     */
    fun match(route: NavRoute, lat: Double, lon: Double, hintIndex: Int): RouteMatch {
        if (route.size < 2) return RouteMatch(0, 0.0, Double.MAX_VALUE)
        val from = (hintIndex - 5).coerceAtLeast(0)
        val to = (hintIndex + 300).coerceAtMost(route.size - 2)
        val windowed = bestInRange(route, lat, lon, from, to)
        if (windowed.offRouteMeters <= 60.0 || (from == 0 && to == route.size - 2)) return windowed
        val full = bestInRange(route, lat, lon, 0, route.size - 2)
        return if (full.offRouteMeters < windowed.offRouteMeters) full else windowed
    }

    private fun bestInRange(route: NavRoute, lat: Double, lon: Double, from: Int, to: Int): RouteMatch {
        // Local flat-earth projection (meters) around the query point - accurate enough
        // over the few hundred meters that matter here.
        val mPerDegLat = 110_574.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(lat))
        var best = RouteMatch(from, route.cumulative[from], Double.MAX_VALUE)
        for (i in from..to) {
            val ax = (route.longitudes[i] - lon) * mPerDegLon
            val ay = (route.latitudes[i] - lat) * mPerDegLat
            val bx = (route.longitudes[i + 1] - lon) * mPerDegLon
            val by = (route.latitudes[i + 1] - lat) * mPerDegLat
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq <= 0.0) 0.0 else ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            val dist = sqrt(px * px + py * py)
            if (dist < best.offRouteMeters) {
                val segLen = route.cumulative[i + 1] - route.cumulative[i]
                best = RouteMatch(i, route.cumulative[i] + t * segLen, dist)
            }
        }
        return best
    }
}
