package com.hespeed.speedometer.ui.main

import android.os.Bundle
import androidx.preference.PreferenceManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.FragmentMapBinding
import com.hespeed.speedometer.location.TrackingState
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!
    private var marker: Marker? = null
    private var hasCenteredOnce = false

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
        binding.mapView.setTileSource(TileSourceFactory.MAPNIK)
        binding.mapView.setMultiTouchControls(true)
        binding.mapView.controller.setZoom(16.0)

        marker = Marker(binding.mapView).also { binding.mapView.overlays.add(it) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    val display = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps)
                    binding.mapSpeedOverlay.text = display.toInt().toString()

                    val lat = snapshot.latitude
                    val lon = snapshot.longitude
                    if (lat != null && lon != null) {
                        val point = GeoPoint(lat, lon)
                        marker?.position = point
                        if (!hasCenteredOnce) {
                            binding.mapView.controller.setCenter(point)
                            hasCenteredOnce = true
                        } else {
                            binding.mapView.controller.animateTo(point)
                        }
                        drawRoute()
                    }
                }
            }
        }
    }

    private fun drawRoute() {
        val points = TrackingState.routeBuffer
        if (points.size < 2) return
        binding.mapView.overlays.removeAll { it is Polyline }
        val line = Polyline().apply {
            setPoints(points.map { GeoPoint(it.latitude, it.longitude) })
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
