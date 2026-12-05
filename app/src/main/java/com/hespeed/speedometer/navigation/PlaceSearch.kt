package com.hespeed.speedometer.navigation

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Search-as-you-type for streets, addresses and places. Combines two sources so results
 * are useful both for street addresses and for named places (shops, malls, hospitals...):
 *  - the phone's built-in geocoder (Google's on most phones) - strong on street addresses;
 *  - Photon (photon.komoot.io), an OpenStreetMap search service designed for
 *    search-as-you-type - strong on named places, and works on phones without Google.
 * Results near the current position are preferred when a position is known.
 */
object PlaceSearch {

    private const val MAX_RESULTS = 10

    suspend fun search(context: Context, query: String, nearLat: Double?, nearLon: Double?): List<Place> = coroutineScope {
        val q = query.trim()
        if (q.length < 2) return@coroutineScope emptyList()
        val geocoderJob = async { withTimeoutOrNull(8_000) { runCatching { geocoder(context, q, nearLat, nearLon) }.getOrNull() } ?: emptyList() }
        val photonJob = async { withTimeoutOrNull(8_000) { runCatching { photon(q, nearLat, nearLon) }.getOrNull() } ?: emptyList() }
        val merged = mutableListOf<Place>()
        for (place in geocoderJob.await() + photonJob.await()) {
            val duplicate = merged.any {
                GeoMath.distance(it.latitude, it.longitude, place.latitude, place.longitude) < 40.0
            }
            if (!duplicate) merged += place
            if (merged.size >= MAX_RESULTS) break
        }
        merged
    }

    // --- Device geocoder -------------------------------------------------------------

    private suspend fun geocoder(context: Context, query: String, nearLat: Double?, nearLon: Double?): List<Place> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.getDefault())
        var results: List<Address> = emptyList()
        if (nearLat != null && nearLon != null) {
            // Prefer the surrounding region (~50 km) first, like a maps app does.
            results = geocode(geocoder, query, doubleArrayOf(nearLat - 0.45, nearLon - 0.55, nearLat + 0.45, nearLon + 0.55))
        }
        if (results.isEmpty()) results = geocode(geocoder, query, null)
        return results.filter { it.hasLatitude() && it.hasLongitude() }.map { it.toPlace() }
    }

    private suspend fun geocode(geocoder: Geocoder, query: String, box: DoubleArray?): List<Address> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
                try {
                    if (box != null) {
                        geocoder.getFromLocationName(query, 6, box[0], box[1], box[2], box[3], listener)
                    } else {
                        geocoder.getFromLocationName(query, 6, listener)
                    }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                runCatching {
                    if (box != null) {
                        geocoder.getFromLocationName(query, 6, box[0], box[1], box[2], box[3])
                    } else {
                        geocoder.getFromLocationName(query, 6)
                    }
                }.getOrNull().orEmpty()
            }
        }
    }

    private fun Address.toPlace(): Place {
        val street = listOfNotNull(thoroughfare, subThoroughfare?.takeIf { it.isNotBlank() }).joinToString(" ")
        val feature = featureName?.takeIf { f ->
            f.isNotBlank() && f != subThoroughfare && f != thoroughfare && !f.all { it.isDigit() }
        }
        val title = feature ?: street.ifBlank { null } ?: locality ?: getAddressLine(0) ?: ""
        val fullLine = getAddressLine(0) ?: listOfNotNull(street.ifBlank { null }, locality).joinToString(", ")
        val subtitle = if (fullLine == title) (locality ?: countryName ?: "") else fullLine
        return Place(title, subtitle, latitude, longitude)
    }

    // --- Photon (OpenStreetMap) ----------------------------------------------------

    private suspend fun photon(query: String, nearLat: Double?, nearLon: Double?): List<Place> = withContext(Dispatchers.IO) {
        val bias = if (nearLat != null && nearLon != null) {
            String.format(Locale.US, "&lat=%.5f&lon=%.5f", nearLat, nearLon)
        } else ""
        val url = "https://photon.komoot.io/api/?q=" + URLEncoder.encode(query, "UTF-8") + "&limit=8" + bias
        val conn = URL(url).openConnection() as HttpURLConnection
        val body = try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "HeSpeedometer/1.0 (Android; github.com/ezerphone/HeSpeedometer)")
            if (conn.responseCode !in 200..299) return@withContext emptyList<Place>()
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val features = JSONObject(body).optJSONArray("features") ?: return@withContext emptyList<Place>()
        val out = mutableListOf<Place>()
        for (i in 0 until features.length()) {
            val feature = features.getJSONObject(i)
            val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val p = feature.optJSONObject("properties") ?: continue
            val name = p.optString("name")
            val street = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotBlank() }.joinToString(" ")
            val city = p.optString("city").ifBlank { p.optString("county") }
            val title = name.ifBlank { street }.ifBlank { city }
            if (title.isBlank()) continue
            val subtitle = listOf(if (name.isNotBlank()) street else "", city, p.optString("country"))
                .filter { it.isNotBlank() && it != title }
                .joinToString(", ")
            out += Place(title, subtitle, coords.getDouble(1), coords.getDouble(0))
        }
        out
    }
}
