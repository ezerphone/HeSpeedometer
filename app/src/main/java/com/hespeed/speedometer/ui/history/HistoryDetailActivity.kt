package com.hespeed.speedometer.ui.history

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.db.AppDatabase
import com.hespeed.speedometer.data.db.RoutePoint
import com.hespeed.speedometer.data.db.Trip
import com.hespeed.speedometer.databinding.ActivityHistoryDetailBinding
import com.hespeed.speedometer.util.AddressResolver
import com.hespeed.speedometer.util.GpxExporter
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.concurrent.TimeUnit

class HistoryDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        Configuration.getInstance().userAgentValue = packageName
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.toolbarTitle.setText(R.string.history_detail_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }
        binding.toolbar.toolbarAction.setImageResource(R.drawable.ic_share)
        binding.toolbar.toolbarAction.visibility = android.view.View.VISIBLE

        binding.detailMapView.setTileSource(TileSourceFactory.MAPNIK)
        binding.detailMapView.setMultiTouchControls(true)

        val tripId = intent.getLongExtra(HistoryListActivity.EXTRA_TRIP_ID, -1L)
        val prefs = Prefs(this)

        lifecycleScope.launch {
            val dao = AppDatabase.getInstance(applicationContext).tripDao()
            val trip = dao.getTrip(tripId) ?: return@launch
            val points = dao.getRoutePoints(tripId)

            binding.toolbar.toolbarAction.setOnClickListener { shareTrip(trip, points) }

            val unit = prefs.speedUnit
            val distanceValue = unit.distanceFromMeters(trip.distanceMeters)
            // Two decimal places under 10 (km/mi/nm) so short trips don't just read "0.0".
            val distanceFormat = if (distanceValue < 10) "%.2f %s" else "%.1f %s"
            binding.detailDistance.text = distanceFormat.format(distanceValue, unit.distanceUnitLabel)
            binding.detailAvg.text = unit.fromMetersPerSecond(trip.avgSpeedMps).toInt().toString()
            binding.detailMax.text = unit.fromMetersPerSecond(trip.maxSpeedMps).toInt().toString()
            val minutes = TimeUnit.MILLISECONDS.toMinutes(trip.endTime - trip.startTime)
            binding.detailDuration.text = "%d:%02d".format(minutes / 60, minutes % 60)

            if (points.isNotEmpty()) {
                val geoPoints = points.map { GeoPoint(it.latitude, it.longitude) }
                binding.detailMapView.overlays.add(Polyline().apply { setPoints(geoPoints) })
                binding.detailMapView.overlays.add(Marker(binding.detailMapView).apply { position = geoPoints.first() })
                binding.detailMapView.overlays.add(Marker(binding.detailMapView).apply { position = geoPoints.last() })
                binding.detailMapView.controller.setZoom(15.0)
                binding.detailMapView.controller.setCenter(geoPoints[geoPoints.size / 2])

                // Reverse-geocode the first/last recorded points into readable place names.
                // Done after the map is already drawn so it never blocks the rest of the screen.
                binding.originText.text = getString(R.string.resolving_address)
                binding.destinationText.text = getString(R.string.resolving_address)
                val first = points.first()
                val last = points.last()
                binding.originText.text = AddressResolver.resolve(applicationContext, first.latitude, first.longitude)
                binding.destinationText.text = AddressResolver.resolve(applicationContext, last.latitude, last.longitude)
            } else {
                binding.originText.text = "-"
                binding.destinationText.text = "-"
            }
        }
    }

    private fun shareTrip(trip: Trip, points: List<RoutePoint>) {
        val file = GpxExporter.exportTrip(this, trip, points)
        val uri = GpxExporter.toShareUris(this, listOf(file)).first()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/gpx+xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.export_share_title)))
    }

    override fun onResume() {
        super.onResume()
        binding.detailMapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.detailMapView.onPause()
    }
}
