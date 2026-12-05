package com.hespeed.speedometer.ui.main

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.FragmentMapBinding
import com.hespeed.speedometer.location.TrackingService
import com.hespeed.speedometer.location.TrackingState
import com.hespeed.speedometer.location.TripRunState
import com.hespeed.speedometer.navigation.GeoMath
import com.hespeed.speedometer.navigation.InstructionBuilder
import com.hespeed.speedometer.navigation.NavPhase
import com.hespeed.speedometer.navigation.NavRoute
import com.hespeed.speedometer.navigation.NavUiState
import com.hespeed.speedometer.navigation.NavigationState
import com.hespeed.speedometer.navigation.Place
import com.hespeed.speedometer.navigation.PlaceSearch
import com.hespeed.speedometer.navigation.RouteClient
import com.hespeed.speedometer.util.AddressResolver
import com.hespeed.speedometer.util.OsmConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * Live map tab, working like a regular maps app:
 *  - shows where you are (even before a trip is started) and the path driven so far;
 *  - a search box with a list of matching streets/places as you type;
 *  - picking a result (or long-pressing the map) shows the destination with the driving
 *    route, its duration/distance and arrival time, and a "Start navigation" button;
 *  - while navigating: the next turn at the top, arrival time / remaining time and
 *    distance at the bottom, with mute and stop buttons. Spoken directions, rerouting and
 *    arrival-time updates are handled by the tracking service (see NavigationEngine), so
 *    they keep working with the screen off.
 */
class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!
    private lateinit var prefs: Prefs
    private lateinit var instructions: InstructionBuilder

    private lateinit var positionMarker: Marker
    private lateinit var trailLine: Polyline
    private lateinit var routeOutline: Polyline
    private lateinit var routeLine: Polyline
    private var destinationMarker: Marker? = null

    private var followMode = true
    private var lastBearingDeg = 0f
    private var lastPoint: GeoPoint? = null
    private var drawnRoute: NavRoute? = null
    private var framedDestination: Place? = null
    private var lastPhase = NavPhase.IDLE

    private var searchJob: Job? = null
    private var previewRouteJob: Job? = null
    private val resultsAdapter = PlaceAdapter { place -> onPlaceChosen(place) }

    // The map's own GPS listener, so it shows your position before a trip is started.
    private var ownLocation: Location? = null
    // Implemented in full (not as a lambda): Android 10 and older call the other methods too.
    private val ownLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            ownLocation = location
            if (TrackingState.snapshot.value.runState == TripRunState.IDLE) {
                onPosition(location.latitude, location.longitude, if (location.hasBearing() && location.speed > 2f) location.bearing else null)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    private var suppressSearch = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        OsmConfig.ensure(requireContext())
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        prefs = Prefs(requireContext())
        instructions = InstructionBuilder(requireContext())
        setupMap()
        setupSearch()
        setupButtons()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    binding.mapSpeedOverlay.text = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps).toInt().toString()
                    val lat = snapshot.latitude
                    val lon = snapshot.longitude
                    if (snapshot.runState != TripRunState.IDLE && lat != null && lon != null) {
                        onPosition(lat, lon, currentTrailBearing())
                    }
                    updateTrail()
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                NavigationState.state.collect { render(it) }
            }
        }
    }

    // ---------------------------------------------------------------- map setup

    private fun setupMap() {
        val map = binding.mapView
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
        map.controller.setZoom(16.5)

        // Layer order (bottom to top): touch events, route, driven trail, destination, you.
        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                hideKeyboardAndResults()
                return false
            }

            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p == null || NavigationState.state.value.phase == NavPhase.NAVIGATING) return false
                onMapPointChosen(p)
                return true
            }
        }))
        routeOutline = Polyline(map).apply {
            outlinePaint.color = Color.parseColor("#0D47A1")
            outlinePaint.strokeWidth = 22f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            isEnabled = false
        }
        routeLine = Polyline(map).apply {
            outlinePaint.color = Color.parseColor("#42A5F5")
            outlinePaint.strokeWidth = 14f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            isEnabled = false
        }
        trailLine = Polyline(map).apply {
            outlinePaint.color = prefs.themeColor
            outlinePaint.strokeWidth = 8f
            outlinePaint.alpha = 160
        }
        positionMarker = Marker(map).apply {
            icon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_nav_arrow)?.mutate()?.also { it.setTint(prefs.themeColor) }
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setFlat(false)
            setInfoWindow(null)
            isEnabled = false
        }
        map.overlays.add(routeOutline)
        map.overlays.add(routeLine)
        map.overlays.add(trailLine)
        map.overlays.add(positionMarker)

        // Touching the map means "let me look around": stop following until recentered.
        map.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                v.parent?.requestDisallowInterceptTouchEvent(true) // don't swipe tabs while panning
                if (followMode && lastPoint != null) {
                    followMode = false
                    binding.mapRecenterButton.visibility = View.VISIBLE
                }
            }
            false
        }

        // Start somewhere sensible instead of the middle of the ocean.
        bestKnownLocation()?.let { onPosition(it.latitude, it.longitude, null, animate = false) }
    }

    private fun onPosition(lat: Double, lon: Double, bearing: Float?, animate: Boolean = true) {
        if (_binding == null) return
        val point = GeoPoint(lat, lon)
        lastPoint = point
        if (bearing != null) lastBearingDeg = bearing
        positionMarker.position = point
        positionMarker.isEnabled = true
        positionMarker.rotation = if (rotateMap()) 0f else -lastBearingDeg
        if (followMode) applyCamera(point, animate)
        binding.mapView.invalidate()
    }

    private fun rotateMap(): Boolean =
        prefs.navigationRotationEnabled && NavigationState.state.value.phase != NavPhase.PREVIEW

    private fun applyCamera(point: GeoPoint, animate: Boolean) {
        binding.mapView.setMapOrientation(if (rotateMap()) normalize(-lastBearingDeg) else 0f)
        if (animate) binding.mapView.controller.animateTo(point) else binding.mapView.controller.setCenter(point)
    }

    private fun currentTrailBearing(): Float? {
        val points = TrackingState.routeBuffer
        if (points.size < 2) return null
        val a = points[points.size - 2]
        val b = points[points.size - 1]
        if (a.latitude == b.latitude && a.longitude == b.longitude) return null
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
        val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) - kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
        return normalize(Math.toDegrees(kotlin.math.atan2(y, x)).toFloat())
    }

    private fun normalize(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    private fun updateTrail() {
        val points = TrackingState.routeBuffer
        trailLine.setPoints(if (points.size >= 2) points.map { GeoPoint(it.latitude, it.longitude) } else emptyList())
        binding.mapView.invalidate()
    }

    // ---------------------------------------------------------------- search

    private fun setupSearch() {
        binding.searchResultsList.layoutManager = LinearLayoutManager(requireContext())
        binding.searchResultsList.adapter = resultsAdapter

        binding.mapSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val text = s?.toString().orEmpty()
                binding.mapSearchClear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                if (suppressSearch || !binding.mapSearchInput.hasFocus()) return
                runSearch(text, debounceMs = 450)
            }
        })
        binding.mapSearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch(binding.mapSearchInput.text?.toString().orEmpty(), debounceMs = 0)
                hideKeyboard()
                true
            } else false
        }
        binding.mapSearchClear.setOnClickListener {
            setSearchText("")
            resultsAdapter.submit(emptyList(), null)
            binding.searchResultsCard.visibility = View.GONE
            if (NavigationState.state.value.phase == NavPhase.PREVIEW) NavigationState.clear()
        }
    }

    private fun runSearch(query: String, debounceMs: Long) {
        searchJob?.cancel()
        if (query.trim().length < 2) {
            binding.searchResultsCard.visibility = View.GONE
            binding.mapSearchProgress.visibility = View.GONE
            return
        }
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            binding.mapSearchProgress.visibility = View.VISIBLE
            val origin = lastPoint
            val results = PlaceSearch.search(requireContext(), query, origin?.latitude, origin?.longitude)
            if (_binding == null) return@launch
            binding.mapSearchProgress.visibility = View.GONE
            resultsAdapter.submit(results, origin)
            binding.searchEmptyText.visibility = if (results.isEmpty()) View.VISIBLE else View.GONE
            binding.searchResultsCard.visibility = View.VISIBLE
        }
    }

    private fun onPlaceChosen(place: Place) {
        searchJob?.cancel()
        binding.mapSearchProgress.visibility = View.GONE
        hideKeyboardAndResults()
        setSearchText(place.title)
        binding.mapSearchInput.clearFocus()
        selectDestination(place)
    }

    private fun onMapPointChosen(point: GeoPoint) {
        hideKeyboardAndResults()
        val place = Place(getString(R.string.nav_selected_point), "", point.latitude, point.longitude)
        selectDestination(place)
        viewLifecycleOwner.lifecycleScope.launch {
            val address = AddressResolver.resolve(requireContext(), point.latitude, point.longitude)
            NavigationState.update {
                val current = it.destination
                if (current != null && samePlace(current, place)) it.copy(destination = current.copy(subtitle = address)) else it
            }
        }
    }

    private fun selectDestination(place: Place) {
        NavigationState.update { NavUiState(phase = NavPhase.PREVIEW, destination = place, routeLoading = true) }
        followMode = false
        binding.mapRecenterButton.visibility = View.VISIBLE
        binding.mapView.controller.animateTo(GeoPoint(place.latitude, place.longitude))

        previewRouteJob?.cancel()
        val origin = lastPoint
        if (origin == null) {
            NavigationState.update { if (samePlace(it.destination, place)) it.copy(routeLoading = false) else it }
            return
        }
        previewRouteJob = viewLifecycleOwner.lifecycleScope.launch {
            val route = RouteClient.fetchRoute(origin.latitude, origin.longitude, place.latitude, place.longitude)
            NavigationState.update {
                if (!samePlace(it.destination, place) || it.phase != NavPhase.PREVIEW) it
                else it.copy(route = route, routeLoading = false, routeFailed = route == null)
            }
        }
    }

    // ---------------------------------------------------------------- buttons

    private fun setupButtons() {
        binding.mapRecenterButton.setOnClickListener {
            followMode = true
            binding.mapRecenterButton.visibility = View.GONE
            if (NavigationState.state.value.phase != NavPhase.PREVIEW) binding.mapView.controller.setZoom(17.5)
            lastPoint?.let { applyCamera(it, animate = true) }
        }
        binding.previewClose.setOnClickListener {
            NavigationState.clear()
            setSearchText("")
        }
        binding.previewStartButton.setOnClickListener { startNavigation() }
        binding.previewExternalButton.setOnClickListener { openInExternalApp() }
        binding.navStopButton.setOnClickListener {
            NavigationState.clear()
            setSearchText("")
            Toast.makeText(requireContext(), R.string.nav_stopped_toast, Toast.LENGTH_SHORT).show()
        }
        binding.navMuteButton.setOnClickListener {
            prefs.navVoiceGuidanceEnabled = !prefs.navVoiceGuidanceEnabled
            updateMuteIcon()
        }
        updateMuteIcon()
    }

    private fun updateMuteIcon() {
        binding.navMuteButton.setImageResource(if (prefs.navVoiceGuidanceEnabled) R.drawable.ic_announce_speed else R.drawable.ic_volume_off)
    }

    private fun startNavigation() {
        val context = requireContext()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, R.string.nav_waiting_location, Toast.LENGTH_SHORT).show()
            return
        }
        NavigationState.update { it.copy(phase = NavPhase.NAVIGATING, progress = null) }
        // Guidance runs in the tracking service (it owns the GPS and keeps going with the
        // screen off), so make sure a trip is running.
        if (TrackingState.snapshot.value.runState == TripRunState.IDLE) {
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java).setAction(TrackingService.ACTION_START))
        }
        followMode = true
        binding.mapRecenterButton.visibility = View.GONE
        binding.mapView.controller.setZoom(17.5)
        lastPoint?.let { applyCamera(it, animate = true) }
    }

    private fun openInExternalApp() {
        val place = NavigationState.state.value.destination ?: return
        val label = Uri.encode(place.title)
        val uri = Uri.parse("geo:${place.latitude},${place.longitude}?q=${place.latitude},${place.longitude}($label)")
        val chooser = Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), getString(R.string.nav_external_chooser))
        try {
            startActivity(chooser)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), R.string.nav_no_external_app, Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- rendering

    private fun render(state: NavUiState) {
        if (_binding == null) return
        val phase = state.phase
        binding.searchBar.visibility = if (phase == NavPhase.NAVIGATING) View.GONE else View.VISIBLE
        if (phase == NavPhase.NAVIGATING) binding.searchResultsCard.visibility = View.GONE
        binding.previewCard.visibility = if (phase == NavPhase.PREVIEW) View.VISIBLE else View.GONE
        binding.navBanner.visibility = if (phase == NavPhase.NAVIGATING) View.VISIBLE else View.GONE
        binding.navBottomCard.visibility = if (phase == NavPhase.NAVIGATING) View.VISIBLE else View.GONE
        if (phase == NavPhase.IDLE && lastPhase != NavPhase.IDLE) {
            setSearchText("")
            followMode = true
            binding.mapRecenterButton.visibility = View.GONE
            lastPoint?.let { applyCamera(it, animate = true) }
        }
        lastPhase = phase

        drawDestination(state.destination)
        drawRoute(if (phase == NavPhase.IDLE) null else state.route)

        when (phase) {
            NavPhase.PREVIEW -> renderPreview(state)
            NavPhase.NAVIGATING -> renderNavigation(state)
            NavPhase.IDLE -> Unit
        }
        binding.mapView.invalidate()
    }

    private fun renderPreview(state: NavUiState) {
        val place = state.destination ?: return
        binding.previewTitle.text = place.title
        binding.previewSubtitle.text = place.subtitle
        binding.previewSubtitle.visibility = if (place.subtitle.isBlank()) View.GONE else View.VISIBLE
        val route = state.route
        binding.previewSummary.text = when {
            route != null -> getString(
                R.string.nav_summary_format,
                instructions.displayDuration(route.durationSeconds),
                instructions.displayDistance(route.lengthMeters),
                instructions.clockTime(System.currentTimeMillis() + (route.durationSeconds * 1000).toLong())
            )
            state.routeLoading -> getString(R.string.nav_route_loading)
            state.routeFailed -> getString(R.string.nav_route_failed)
            else -> getString(R.string.nav_waiting_location)
        }
        // Frame the whole route once, the first time it's shown for this destination.
        if (route != null && !samePlace(framedDestination, place)) {
            framedDestination = place
            val points = (0 until route.size step maxOf(1, route.size / 200)).map { GeoPoint(route.latitudes[it], route.longitudes[it]) } +
                GeoPoint(place.latitude, place.longitude)
            binding.mapView.setMapOrientation(0f)
            binding.mapView.post {
                if (_binding != null) {
                    runCatching { binding.mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.25f), true) }
                }
            }
        }
    }

    private fun renderNavigation(state: NavUiState) {
        val route = state.route
        val progress = state.progress
        when {
            state.rerouting -> {
                binding.navManeuverDistance.text = ""
                binding.navManeuverText.text = getString(R.string.nav_rerouting_banner)
            }
            route == null || progress == null -> {
                binding.navManeuverDistance.text = ""
                binding.navManeuverText.text = getString(
                    when {
                        state.routeFailed -> R.string.nav_route_failed
                        route == null -> R.string.nav_route_loading
                        else -> R.string.nav_waiting_location
                    }
                )
            }
            else -> {
                val step = route.steps[progress.nextStepIndex.coerceIn(0, route.steps.size - 1)]
                val (icon, rotation) = instructions.icon(step)
                binding.navManeuverIcon.setImageResource(icon)
                binding.navManeuverIcon.rotation = rotation
                binding.navManeuverDistance.text = instructions.displayDistance(progress.distanceToManeuverMeters)
                binding.navManeuverText.text = instructions.action(step)
            }
        }
        if (progress != null) {
            binding.navArrivalText.text = getString(R.string.nav_arrival_format, instructions.clockTime(progress.arrivalTimeMillis))
            binding.navRemainingText.text = getString(
                R.string.nav_remaining_format,
                instructions.displayDuration(progress.remainingSeconds),
                instructions.displayDistance(progress.remainingMeters)
            )
        } else if (route != null) {
            binding.navArrivalText.text = getString(
                R.string.nav_arrival_format,
                instructions.clockTime(System.currentTimeMillis() + (route.durationSeconds * 1000).toLong())
            )
            binding.navRemainingText.text = getString(
                R.string.nav_remaining_format,
                instructions.displayDuration(route.durationSeconds),
                instructions.displayDistance(route.lengthMeters)
            )
        } else {
            binding.navArrivalText.text = ""
            binding.navRemainingText.text = ""
        }
        updateMuteIcon()
    }

    private fun drawDestination(place: Place?) {
        val map = binding.mapView
        val existing = destinationMarker
        if (place == null) {
            if (existing != null) map.overlays.remove(existing)
            destinationMarker = null
            framedDestination = null
            return
        }
        if (existing != null && existing.position.latitude == place.latitude && existing.position.longitude == place.longitude) return
        framedDestination = null
        if (existing != null) map.overlays.remove(existing)
        val marker = Marker(map).apply {
            position = GeoPoint(place.latitude, place.longitude)
            icon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_destination_pin)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            setInfoWindow(null)
        }
        // Just below the position marker, which stays on top.
        val index = map.overlays.indexOf(positionMarker).let { if (it < 0) map.overlays.size else it }
        map.overlays.add(index, marker)
        destinationMarker = marker
    }

    private fun drawRoute(route: NavRoute?) {
        if (route === drawnRoute) return
        drawnRoute = route
        if (route == null) {
            routeOutline.isEnabled = false
            routeLine.isEnabled = false
            routeOutline.setPoints(emptyList())
            routeLine.setPoints(emptyList())
            return
        }
        val points = (0 until route.size).map { GeoPoint(route.latitudes[it], route.longitudes[it]) }
        routeOutline.setPoints(points)
        routeLine.setPoints(points)
        routeOutline.isEnabled = true
        routeLine.isEnabled = true
    }

    // ---------------------------------------------------------------- helpers

    private fun samePlace(a: Place?, b: Place): Boolean =
        a != null && a.latitude == b.latitude && a.longitude == b.longitude

    /** Changes the search box text without kicking off a new search. */
    private fun setSearchText(text: String) {
        suppressSearch = true
        binding.mapSearchInput.setText(text)
        suppressSearch = false
        binding.mapSearchClear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun hideKeyboardAndResults() {
        if (_binding == null) return
        binding.searchResultsCard.visibility = View.GONE
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(binding.mapSearchInput.windowToken, 0)
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun bestKnownLocation(): Location? {
        val snapshot = TrackingState.snapshot.value
        val snapLat = snapshot.latitude
        val snapLon = snapshot.longitude
        if (snapLat != null && snapLon != null) {
            return Location("snapshot").apply {
                latitude = snapLat
                longitude = snapLon
            }
        }
        ownLocation?.let { return it }
        if (!hasLocationPermission()) return null
        val lm = requireContext().getSystemService(LocationManager::class.java) ?: return null
        return lm.allProviders.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    override fun onResume() {
        super.onResume()
        _binding?.mapView?.onResume()
        if (hasLocationPermission()) {
            val lm = requireContext().getSystemService(LocationManager::class.java)
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (lm?.isProviderEnabled(provider) == true) {
                    runCatching { lm.requestLocationUpdates(provider, 2000L, 0f, ownLocationListener) }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        _binding?.mapView?.onPause()
        requireContext().getSystemService(LocationManager::class.java)?.removeUpdates(ownLocationListener)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchJob?.cancel()
        previewRouteJob?.cancel()
        drawnRoute = null
        destinationMarker = null
        framedDestination = null
        _binding = null
    }

    // ---------------------------------------------------------------- results list

    private class PlaceAdapter(private val onClick: (Place) -> Unit) : RecyclerView.Adapter<PlaceAdapter.Holder>() {
        private var items: List<Place> = emptyList()
        private var origin: GeoPoint? = null

        @SuppressLint("NotifyDataSetChanged")
        fun submit(newItems: List<Place>, from: GeoPoint?) {
            items = newItems
            origin = from
            notifyDataSetChanged()
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.placeTitle)
            val subtitle: TextView = view.findViewById(R.id.placeSubtitle)
            val distance: TextView = view.findViewById(R.id.placeDistance)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_place, parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val place = items[position]
            holder.title.text = place.title
            holder.subtitle.text = place.subtitle
            holder.subtitle.visibility = if (place.subtitle.isBlank()) View.GONE else View.VISIBLE
            val from = origin
            if (from != null) {
                val meters = GeoMath.distance(from.latitude, from.longitude, place.latitude, place.longitude)
                holder.distance.text = InstructionBuilder(holder.itemView.context).displayDistance(meters)
                holder.distance.visibility = View.VISIBLE
            } else {
                holder.distance.visibility = View.GONE
            }
            holder.itemView.setOnClickListener { onClick(place) }
        }
    }
}
