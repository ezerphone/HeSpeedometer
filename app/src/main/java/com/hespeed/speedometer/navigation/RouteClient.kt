package com.hespeed.speedometer.navigation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Gets a real driving route (road geometry + turn-by-turn maneuvers) from a public OSRM
 * routing server built on OpenStreetMap data. No API key needed. Tries the main public
 * server first and a second public mirror if the first fails or is unreachable.
 *
 * Note: these servers don't have live traffic, so durations are typical driving times.
 */
object RouteClient {

    private val SERVERS = listOf(
        "https://router.project-osrm.org/route/v1/driving/",
        "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
    )

    /**
     * @param headingDegrees direction the car is currently moving in, if known; lets the
     * router start the route in that direction instead of suggesting a U-turn.
     */
    suspend fun fetchRoute(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        headingDegrees: Float? = null
    ): NavRoute? = withContext(Dispatchers.IO) {
        val coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", fromLon, fromLat, toLon, toLat)
        val bearings = headingDegrees?.let {
            String.format(Locale.US, "&bearings=%d,60;", ((it.toInt() % 360) + 360) % 360)
        } ?: ""
        val query = "?overview=full&geometries=geojson&steps=true&alternatives=false$bearings"
        for (server in SERVERS) {
            val route = runCatching { parse(httpGet(server + coords + query)) }.getOrNull()
            if (route != null) return@withContext route
        }
        null
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "HeSpeedometer/1.0 (Android; github.com/ezerphone/HeSpeedometer)")
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(body: String): NavRoute? {
        val root = JSONObject(body)
        if (root.optString("code") != "Ok") return null
        val routes = root.optJSONArray("routes") ?: return null
        if (routes.length() == 0) return null
        val route = routes.getJSONObject(0)

        val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
        val n = coords.length()
        if (n < 2) return null
        val lats = DoubleArray(n)
        val lons = DoubleArray(n)
        for (i in 0 until n) {
            val c = coords.getJSONArray(i)
            lons[i] = c.getDouble(0)
            lats[i] = c.getDouble(1)
        }
        val cumulative = GeoMath.cumulative(lats, lons)

        val steps = mutableListOf<RouteStep>()
        val legs = route.optJSONArray("legs")
        var searchFrom = 0
        if (legs != null) {
            for (l in 0 until legs.length()) {
                val legSteps = legs.getJSONObject(l).optJSONArray("steps") ?: continue
                for (s in 0 until legSteps.length()) {
                    val step = legSteps.getJSONObject(s)
                    val maneuver = step.getJSONObject("maneuver")
                    val loc = maneuver.getJSONArray("location")
                    val mLon = loc.getDouble(0)
                    val mLat = loc.getDouble(1)
                    // Maneuver points sit on route vertices; find the matching vertex,
                    // searching forward so a route that crosses itself maps correctly.
                    var bestIdx = searchFrom
                    var bestDist = Double.MAX_VALUE
                    for (i in searchFrom until n) {
                        val d = GeoMath.distance(mLat, mLon, lats[i], lons[i])
                        if (d < bestDist) {
                            bestDist = d
                            bestIdx = i
                        }
                        if (d < 0.5) break
                    }
                    searchFrom = bestIdx
                    val name = step.optString("name").ifBlank { step.optString("ref") }
                    steps += RouteStep(
                        type = maneuver.optString("type"),
                        modifier = maneuver.optString("modifier").ifBlank { null },
                        exit = if (maneuver.has("exit")) maneuver.optInt("exit") else null,
                        name = name,
                        distanceMeters = step.optDouble("distance", 0.0),
                        durationSeconds = step.optDouble("duration", 0.0),
                        maneuverLat = mLat,
                        maneuverLon = mLon,
                        startAlong = cumulative[bestIdx]
                    )
                }
            }
        }
        if (steps.isEmpty()) return null
        return NavRoute(lats, lons, cumulative, steps, route.optDouble("duration", 0.0))
    }
}
