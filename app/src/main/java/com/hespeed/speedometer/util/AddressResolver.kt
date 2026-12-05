package com.hespeed.speedometer.util

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Turns a lat/lon into a short, human-readable place name (street + city when available),
 * so a trip's origin/destination read as a place instead of raw coordinates. Falls back to
 * formatted coordinates if geocoding is unavailable or fails (no network, no geocoder on the
 * device, etc.) - callers should never be left with a blank label.
 */
object AddressResolver {

    suspend fun resolve(context: Context, latitude: Double, longitude: Double): String {
        val address = runCatching { geocodeAddress(context, latitude, longitude) }.getOrNull()
        val short = address?.let { formatAddress(it) }
        return short ?: formatCoordinates(latitude, longitude)
    }

    /** Just the street name (thoroughfare), or null if it can't be resolved - used for the
     * "announce the street name" voice feature, where a coordinate fallback would be useless. */
    suspend fun resolveStreetName(context: Context, latitude: Double, longitude: Double): String? {
        val address = runCatching { geocodeAddress(context, latitude, longitude) }.getOrNull()
        return address?.thoroughfare?.takeIf { it.isNotBlank() }
    }

    /** Forward-geocodes a free-text query (an address, place name, etc.) into a lat/lon, for
     * the map's "search for a destination" box - the manual alternative to long-pressing the
     * map. Returns null if geocoding is unavailable, there's no network, or nothing matched. */
    suspend fun search(context: Context, query: String): Address? {
        if (!Geocoder.isPresent() || query.isBlank()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                try {
                    geocoder.getFromLocationName(query, 1) { results ->
                        cont.resume(results.firstOrNull())
                    }
                } catch (e: Exception) {
                    cont.resume(null)
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocationName(query, 1)?.firstOrNull() }.getOrNull()
            }
        }
    }

    private suspend fun geocodeAddress(context: Context, latitude: Double, longitude: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                try {
                    geocoder.getFromLocation(latitude, longitude, 1) { results ->
                        cont.resume(results.firstOrNull())
                    }
                } catch (e: Exception) {
                    cont.resume(null)
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
            }
        }
    }

    private fun formatAddress(address: Address): String? {
        val street = listOfNotNull(address.thoroughfare, address.subThoroughfare.takeIf { !it.isNullOrBlank() })
            .joinToString(" ").trim()
        val city = address.locality ?: address.subAdminArea
        return when {
            street.isNotBlank() && city != null -> "$street, $city"
            city != null -> city
            street.isNotBlank() -> street
            else -> address.getAddressLine(0)
        }
    }

    private fun formatCoordinates(latitude: Double, longitude: Double): String =
        "%.4f, %.4f".format(latitude, longitude)
}
