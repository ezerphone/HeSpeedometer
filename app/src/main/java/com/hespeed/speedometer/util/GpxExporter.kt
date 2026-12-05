package com.hespeed.speedometer.util

import android.content.Context
import androidx.core.content.FileProvider
import com.hespeed.speedometer.data.db.RoutePoint
import com.hespeed.speedometer.data.db.Trip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Builds standard GPX 1.1 files from saved trips, so routes can be opened in other mapping
 * tools (Google Earth, GPX Studio, Strava, etc.) instead of being locked inside the app.
 */
object GpxExporter {

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val fileNameFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US)

    /** Writes one GPX file per trip into the app's cache export folder and returns the files. */
    fun exportTrips(context: Context, trips: List<Pair<Trip, List<RoutePoint>>>): List<File> {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        // Clear anything left over from a previous export so the share sheet never offers a stale file.
        dir.listFiles()?.forEach { it.delete() }
        return trips.map { (trip, points) ->
            val file = File(dir, "trip_${trip.id}_${fileNameFormat.format(Date(trip.startTime))}.gpx")
            file.writeText(buildGpx(trip, points))
            file
        }
    }

    fun exportTrip(context: Context, trip: Trip, points: List<RoutePoint>): File =
        exportTrips(context, listOf(trip to points)).first()

    /** content:// URIs (via FileProvider) ready to attach to a share Intent. */
    fun toShareUris(context: Context, files: List<File>): List<android.net.Uri> =
        files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }

    private fun buildGpx(trip: Trip, points: List<RoutePoint>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"HeSpeedometer\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <metadata><time>${isoFormat.format(Date(trip.startTime))}</time></metadata>\n")
        sb.append("  <trk>\n")
        sb.append("    <name>Trip ${trip.id}</name>\n")
        sb.append("    <trkseg>\n")
        for (p in points) {
            sb.append("      <trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\">\n")
            sb.append("        <time>${isoFormat.format(Date(p.timestamp))}</time>\n")
            sb.append("        <extensions><speed>${p.speedMps}</speed></extensions>\n")
            sb.append("      </trkpt>\n")
        }
        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")
        return sb.toString()
    }
}
