package com.hespeed.speedometer.ui.main

import android.os.Bundle
import android.view.MotionEvent
import androidx.preference.PreferenceManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.FragmentMapBinding
import com.hespeed.speedometer.location.TrackingState
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Live map tab: shows exactly where the driver is right now and the path driven so far,
 * the way a turn-by-turn navigation app would - a direction-of-travel arrow at the current
 * position, optionally with the whole map rotated so "forward" is always up, auto-following
 * the live GPS fix with a recenter button for when the user pans away to look around.
 */
class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!
    private var marker: Marker? = null
    private var prefsField: Prefs? = null

    // True while the map should keep auto-centering/auto-rotating on the live position.
    // Turned off the moment the user touches the map to look around, and back on when they
    // tap the recenter button.
    private var followMode = true
    private var lastBearingDeg = 0f
    private var lastPoint: GeoPoint? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        Configuration.getInstance().load(
            requireContext(), PreferenceManager.getDefaultSharedPreferences(requireContext())
        )
        Configuration.getInstance().userAgentValue = requireContext().packageName
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val prefs = Prefs(requireContext())
        prefsField = prefs
        binding.mapView.setTileSource(TileSourceFactory.MAPNIK)
        binding.mapView.setMultiTouchControls(true)
        binding.mapView.controller.setZoom(17.5)

        marker = Marker(binding.mapView).apply {
            icon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_nav_arrow)?.mutate()?.also {
                it.setTint(prefs.themeColor)
            }
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setFlat(false) // rotation below is screen-relative, independent of map rotation
            setInfoWindow(null)
        }
        binding.mapView.overlays.add(marker)

        // Any direct touch means the user wants to look around; stop auto-following until
        // they explicitly ask to come back (recenter button). Returning false lets the
        // normal pan/zoom/rotate gestures still happen.
        binding.mapView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && followMode) {
                followMode = false
                binding.mapRecenterButton.visibility = View.VISIBLE
            }
            false
        }

        binding.mapRecenterButton.setOnClickListener {
            followMode = true
            binding.mapRecenterButton.visibility = View.GONE
            lastPoint?.let { applyCameraPosition(it, lastBearingDeg, animate = true) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    val display = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps)
                    binding.mapSpeedOverlay.text = display.toInt().toString()

                    val lat = snapshot.latitude
                    val lon = snapshot.longitude
                    if (lat != null && lon != null) {
                        val point = GeoPoint(lat, lon)
                        val bearing = currentBearing()
                        lastBearingDeg = bearing
                        lastPoint = point

                        marker?.position = point
                        marker?.rotation = if (prefs.navigationRotationEnabled) 0f else -bearing

                        if (followMode) {
                            applyCameraPosition(point, bearing, animate = true)
                        }
                        drawRoute()
                    }
                }
            }
        }
    }

    /** Centers (and, in nav mode, rotates) the map on the given point/bearing. */
    private fun applyCameraPosition(point: GeoPoint, bearingDeg: Float, animate: Boolean) {
        val navMode = prefsField?.navigationRotationEnabled == true
        binding.mapView.setMapOrientation(if (navMode) normalizeDegrees(-bearingDeg) else 0f)
        if (animate) {
            binding.mapView.controller.animateTo(point)
        } else {
            binding.mapView.controller.setCenter(point)
        }
    }

    /** Initial bearing (degrees, 0-360, clockwise from true north) between the last two
     * accepted route points, so the arrow/map orientation reflects the actual direction of
     * travel rather than raw GPS noise. Falls back to the previous value if there aren't
     * yet two points to compare (e.g. right at trip start). */
    private fun currentBearing(): Float {
        val points = TrackingState.routeBuffer
        if (points.size < 2) return lastBearingDeg
        val a = points[points.size - 2]
        val b = points[points.size - 1]
        if (a.latitude == b.latitude && a.longitude == b.longitude) return lastBearingDeg

        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val deltaLon = Math.toRadians(b.longitude - a.longitude)
        val y = sin(deltaLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(deltaLon)
        val bearing = Math.toDegrees(atan2(y, x))
        return normalizeDegrees(bearing.toFloat())
    }

    private fun normalizeDegrees(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    private fun drawRoute() {
        val points = TrackingState.routeBuffer
        if (points.size < 2) return
        binding.mapView.overlays.removeAll { it is Polyline }
        val line = Polyline().apply {
            setPoints(points.map { GeoPoint(it.latitude, it.longitude) })
            outlinePaint.color = prefsField?.themeColor ?: resources.getColor(R.color.primary, null)
            outlinePaint.strokeWidth = 10f
        }
        binding.mapView.overlays.add(0, line)
    }

    override fun onResume() {
        super.onResume()
        _binding?.mapView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        _binding?.mapView?.onPause()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
