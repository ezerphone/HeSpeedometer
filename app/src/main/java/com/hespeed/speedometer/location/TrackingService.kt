package com.hespeed.speedometer.location

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.view.KeyEvent
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.VolumeProviderCompat
import com.hespeed.speedometer.App
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.db.AppDatabase
import com.hespeed.speedometer.data.db.RoutePoint
import com.hespeed.speedometer.data.db.Trip
import com.hespeed.speedometer.navigation.NavigationEngine
import com.hespeed.speedometer.navigation.NavigationState
import com.hespeed.speedometer.ui.main.MainActivity
import com.hespeed.speedometer.util.AddressResolver
import com.hespeed.speedometer.util.TtsHelper
import com.hespeed.speedometer.util.VibrationHelper
import com.hespeed.speedometer.widget.SpeedAppWidgetProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the GPS fix for as long as a trip is running or paused.
 * It publishes every update to [TrackingState], which the UI, widget and floating window read.
 */
class TrackingService : LifecycleService() {

    private lateinit var locationManager: LocationManager
    private lateinit var prefs: Prefs
    private var ttsHelper: TtsHelper? = null

    private var tripStartTime = 0L
    private var pausedAccumulatedMs = 0L
    private var pauseStartedAt = 0L
    private var lastAcceptedLocation: Location? = null
    private var satellitesUsed = 0
    private var tickerJob: Job? = null

    // Street-name announcement throttle state (see maybeCheckStreetName()).
    private var lastStreetCheckAt = 0L
    private var lastStreetCheckLocation: Location? = null
    private var lastAnnouncedStreet: String? = null
    private var streetCheckInFlight = false

    private lateinit var navigationEngine: NavigationEngine
    private var lastHeadsetAnnounceAt = 0L

    private var mediaSession: MediaSessionCompat? = null

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
            }
            satellitesUsed = used
            TrackingState.update { it.copy(satellitesUsed = used, gpsSignal = GpsSignal.fromSatellitesUsed(used)) }
        }
    }

    // Implemented in full (not as a lambda): Android 10 and older call the other methods too.
    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onLocation(location)

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        prefs = Prefs(this)
        ttsHelper = TtsHelper(this)
        navigationEngine = NavigationEngine(this, lifecycleScope, prefs) { text, urgent ->
            if (urgent) ttsHelper?.speakUrgent(text) else ttsHelper?.speakNow(text)
        }
        setupMediaSession()
    }

    /**
     * Lets a headset/earbud's buttons control the trip without touching the phone:
     *  - the single play-pause button (what every headset has, wired or BT) AND the
     *    volume-up button both announce the current speed out loud - the thing most worth
     *    knowing hands-free while driving. Volume-up is captured via a [VolumeProviderCompat]
     *    (the documented way to take over hardware volume buttons for a media session, since
     *    raw volume key presses are normally intercepted by the system's own volume handling
     *    before they ever reach onMediaButtonEvent); as a side effect, while a trip is active
     *    the hardware volume buttons stop adjusting media/ring volume and only trigger this.
     *  - the "next track" button/gesture (many earbuds map a double-tap or a second button
     *    to this via AVRCP) pauses/resumes the trip, the same toggle as the big Start/Pause
     *    button in the app.
     * Deliberately no "stop" mapping (less reversible, better left to a deliberate tap), and
     * can't start a brand new trip from idle: this service, and so this media session, only
     * exists once a trip has already been started.
     */
    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "HeSpeedometerSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                @Suppress("DEPRECATION")
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    if (!prefs.headsetControlEnabled) return false
                    val event = mediaButtonIntent
                        .getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                    val isPlayPauseKey = event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
                        event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                        event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
                        event.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
                    if (!isPlayPauseKey) return false
                    // Consume both the press and the release, announce once (on the press).
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) announceFromHeadset()
                    return true
                }

                // Some Bluetooth stacks deliver the earbud button as a play/pause command
                // rather than as a key press - treat those exactly the same way.
                override fun onPlay() {
                    if (prefs.headsetControlEnabled) announceFromHeadset()
                }

                override fun onPause() {
                    if (prefs.headsetControlEnabled) announceFromHeadset()
                }

                override fun onSkipToNext() {
                    if (!prefs.headsetControlEnabled) return
                    toggleFromHeadset()
                }
            })
            setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_PLAY or
                            PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                    )
                    .setState(PlaybackStateCompat.STATE_PLAYING, 0, 1f)
                    .build()
            )
            if (prefs.volumeKeyAnnounceEnabled) {
                setPlaybackToRemote(object : VolumeProviderCompat(
                    VOLUME_CONTROL_RELATIVE, MAX_FAKE_VOLUME, MAX_FAKE_VOLUME / 2
                ) {
                    override fun onAdjustVolume(direction: Int) {
                        if (direction > 0) announceFromHeadset()
                        // direction < 0 (volume down) is intentionally left unmapped.
                    }
                })
            }
            isActive = true
        }
    }

    /** A single physical press can arrive both as a key event and as a play/pause command;
     * only announce once per press. */
    private fun announceFromHeadset() {
        val now = System.currentTimeMillis()
        if (now - lastHeadsetAnnounceAt < 1500L) return
        lastHeadsetAnnounceAt = now
        announceCurrentSpeed()
    }

    private fun toggleFromHeadset() {
        when (TrackingState.snapshot.value.runState) {
            TripRunState.RUNNING -> pauseTrip()
            TripRunState.PAUSED -> resumeTrip()
            TripRunState.IDLE -> { /* can't start a brand new trip from here - see setupMediaSession() */ }
        }
    }

    /** Speaks the current speed on demand - always, bypassing the overspeed-alert throttle,
     * since this is a deliberate one-off request (a button press) rather than a repeating
     * alert that needs rate-limiting. */
    private fun announceCurrentSpeed() {
        val unit = prefs.speedUnit
        val displayed = unit.fromMetersPerSecond(TrackingState.snapshot.value.currentSpeedMps).toInt()
        ttsHelper?.speakNow(getString(R.string.current_speed_voice_message, displayed, getString(unit.labelRes)))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startTrip()
            ACTION_PAUSE -> pauseTrip()
            ACTION_RESUME -> resumeTrip()
            ACTION_STOP -> stopTrip()
            ACTION_ANNOUNCE_SPEED -> announceCurrentSpeed()
        }
        return START_STICKY
    }

    private fun hasLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun startTrip() {
        if (!hasLocationPermission()) {
            stopSelf()
            return
        }
        TrackingState.reset()
        tripStartTime = System.currentTimeMillis()
        pausedAccumulatedMs = 0L
        lastAcceptedLocation = null
        lastStreetCheckAt = 0L
        lastStreetCheckLocation = null
        lastAnnouncedStreet = null
        TrackingState.update { it.copy(runState = TripRunState.RUNNING, vehicleOrdinal = prefs.vehicleType.ordinal) }

        startForeground(NOTIFICATION_ID, buildNotification())
        requestLocationUpdates()
        startTicker()
        // Make this app the one Android sends headset button presses to.
        ttsHelper?.primeMediaButtons()
    }

    /**
     * Advances elapsed time, and therefore the average-speed figure too, on its own clock -
     * independent of whether GPS fixes are arriving. Without this the duration (and the
     * stats derived from it) would freeze any time the signal is weak or searching.
     */
    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            while (true) {
                delay(1000L)
                if (TrackingState.snapshot.value.runState == TripRunState.RUNNING) {
                    val elapsed = System.currentTimeMillis() - tripStartTime - pausedAccumulatedMs
                    TrackingState.update { it.copy(elapsedMillis = elapsed.coerceAtLeast(0)) }
                    updateNotification()
                    SpeedAppWidgetProvider.pushUpdate(applicationContext)
                }
            }
        }
    }

    private fun pauseTrip() {
        pauseStartedAt = System.currentTimeMillis()
        TrackingState.update { it.copy(runState = TripRunState.PAUSED) }
    }

    private fun resumeTrip() {
        if (pauseStartedAt > 0) {
            pausedAccumulatedMs += System.currentTimeMillis() - pauseStartedAt
            pauseStartedAt = 0
        }
        TrackingState.update { it.copy(runState = TripRunState.RUNNING) }
        ttsHelper?.primeMediaButtons()
    }

    private fun stopTrip() {
        val snapshot = TrackingState.snapshot.value
        val routePoints = TrackingState.routeBuffer.toList()
        if (snapshot.distanceMeters > 5.0 && routePoints.size > 1) {
            lifecycleScope.launch {
                val dao = AppDatabase.getInstance(applicationContext).tripDao()
                val tripId = dao.insertTrip(
                    Trip(
                        startTime = tripStartTime,
                        endTime = System.currentTimeMillis(),
                        distanceMeters = snapshot.distanceMeters,
                        avgSpeedMps = snapshot.avgSpeedMps,
                        maxSpeedMps = snapshot.maxSpeedMps,
                        vehicleType = snapshot.vehicleOrdinal
                    )
                )
                dao.insertRoutePoints(routePoints.map { it.copy(tripId = tripId) })
            }
        }
        removeLocationUpdates()
        tickerJob?.cancel()
        TrackingState.update { it.copy(runState = TripRunState.IDLE) }
        TrackingState.clearRoute()
        // Navigation follows the trip's GPS; it can't continue once the trip ends.
        NavigationState.clear()
        navigationEngine.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun requestLocationUpdates() {
        if (!hasLocationPermission()) return
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            locationManager.registerGnssStatusCallback(gnssCallback, null)
        }
    }

    private fun removeLocationUpdates() {
        locationManager.removeUpdates(locationListener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            locationManager.unregisterGnssStatusCallback(gnssCallback)
        }
    }

    private fun onLocation(location: Location) {
        val current = TrackingState.snapshot.value
        if (current.runState != TripRunState.RUNNING) {
            // Still report position/speed even when idle/paused so the dashboard is live,
            // but do not accumulate distance or elapsed time.
            TrackingState.update {
                it.copy(
                    currentSpeedMps = if (location.hasSpeed()) location.speed else 0f,
                    latitude = location.latitude,
                    longitude = location.longitude
                )
            }
            navigationEngine.onLocation(location, if (location.hasSpeed()) location.speed else 0f)
            return
        }

        val speedMps = if (location.hasSpeed()) location.speed else estimateSpeed(location)
        var addedDistance = 0.0
        val prev = lastAcceptedLocation
        // Filter GPS jitter: only accept fixes with reasonable accuracy, and only add
        // distance when actually moving (this is what keeps a stationary trip's distance flat).
        val accuracyOk = !location.hasAccuracy() || location.accuracy <= 30f
        if (accuracyOk) {
            if (prev != null && speedMps > 0.6f) {
                addedDistance = prev.distanceTo(location).toDouble()
            }
            lastAcceptedLocation = location
            TrackingState.appendRoutePoint(
                RoutePoint(tripId = 0, latitude = location.latitude, longitude = location.longitude, speedMps = speedMps, timestamp = System.currentTimeMillis())
            )
        }

        val elapsed = System.currentTimeMillis() - tripStartTime - pausedAccumulatedMs
        val previousMaxMps = current.maxSpeedMps
        val newMaxMps = maxOf(previousMaxMps, speedMps)

        TrackingState.update {
            it.copy(
                currentSpeedMps = speedMps,
                maxSpeedMps = newMaxMps,
                distanceMeters = it.distanceMeters + addedDistance,
                elapsedMillis = elapsed.coerceAtLeast(0),
                latitude = location.latitude,
                longitude = location.longitude
            )
        }

        if (newMaxMps > previousMaxMps) {
            val isAllTimeRecord = TrackingState.reportSpeedReading(newMaxMps)
            if (isAllTimeRecord) prefs.allTimeMaxSpeedMps = newMaxMps
            announceNewRecord(previousMaxMps, newMaxMps, isAllTimeRecord)
        }
        checkOverspeed(speedMps)
        maybeCheckStreetName(location)
        navigationEngine.onLocation(location, speedMps)
        updateNotification()
        SpeedAppWidgetProvider.pushUpdate(applicationContext)
    }

    /**
     * Reverse-geocodes the current location at most once every [STREET_CHECK_INTERVAL_MS] (or
     * sooner once the driver has moved [STREET_CHECK_MIN_DISTANCE_M]), and announces the street
     * name out loud the moment it differs from the last one announced. Geocoding needs network
     * access and shouldn't run on every single GPS fix, hence the throttle; [streetCheckInFlight]
     * additionally guards against a slow lookup overlapping with the next one.
     */
    private fun maybeCheckStreetName(location: Location) {
        if (!prefs.streetNameAnnounceEnabled || streetCheckInFlight) return
        val now = System.currentTimeMillis()
        val movedEnough = lastStreetCheckLocation?.let { it.distanceTo(location) >= STREET_CHECK_MIN_DISTANCE_M } ?: true
        val timeElapsed = now - lastStreetCheckAt >= STREET_CHECK_INTERVAL_MS
        if (!movedEnough && !timeElapsed) return

        lastStreetCheckAt = now
        lastStreetCheckLocation = location
        streetCheckInFlight = true
        lifecycleScope.launch {
            val street = runCatching {
                AddressResolver.resolveStreetName(applicationContext, location.latitude, location.longitude)
            }.getOrNull()
            streetCheckInFlight = false
            if (!street.isNullOrBlank() && street != lastAnnouncedStreet) {
                lastAnnouncedStreet = street
                ttsHelper?.speakNow(getString(R.string.street_announce_voice_message, street))
            }
        }
    }

    private fun estimateSpeed(location: Location): Float {
        val prev = lastAcceptedLocation ?: return 0f
        val dtSeconds = (location.time - prev.time) / 1000.0
        if (dtSeconds <= 0) return 0f
        return (prev.distanceTo(location) / dtSeconds).toFloat()
    }

    /**
     * Speaks out loud whenever the trip's top speed is beaten, so the driver doesn't need to
     * glance at the screen to know. Compares the *displayed* (rounded, unit-converted) value
     * rather than the raw meters/second figure, so GPS micro-jitter doesn't trigger repeated
     * announcements for a speed the driver wouldn't even see change on screen. Only announces
     * once actually moving at real road speed (>= 20 km/h) - otherwise low-speed GPS noise
     * while parking/maneuvering would keep "setting new records" and announcing them.
     */
    private fun announceNewRecord(previousMaxMps: Float, newMaxMps: Float, isAllTimeRecord: Boolean) {
        if (!prefs.recordVoiceAlertEnabled) return
        if (newMaxMps < MIN_RECORD_ANNOUNCE_SPEED_MPS) return
        val unit = prefs.speedUnit
        val previousDisplayed = unit.fromMetersPerSecond(previousMaxMps).toInt()
        val newDisplayed = unit.fromMetersPerSecond(newMaxMps).toInt()
        if (newDisplayed <= previousDisplayed || newDisplayed <= 0) return
        val message = if (isAllTimeRecord) {
            getString(R.string.new_all_time_record_voice_message, newDisplayed, getString(unit.labelRes))
        } else {
            getString(R.string.new_record_voice_message, newDisplayed, getString(unit.labelRes))
        }
        ttsHelper?.speakNow(message)
    }

    private fun checkOverspeed(speedMps: Float) {
        if (!prefs.speedLimitEnabled) return
        val limitMps = prefs.speedLimitKmh / 3.6f
        if (speedMps > limitMps) {
            VibrationHelper.overspeedPulse(this)
            if (prefs.voiceAlertEnabled) {
                ttsHelper?.speakThrottled(getString(R.string.overspeed_voice_message))
            }
        }
    }

    private fun buildNotification(): Notification {
        val snapshot = TrackingState.snapshot.value
        val speed = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps).toInt()
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // A guaranteed, always-reachable way to hear the current speed out loud: a plain
        // notification-action tap, independent of whatever headset/Bluetooth button mapping
        // does or doesn't work on a given device/accessory.
        val announceSpeedIntent = PendingIntent.getService(
            this, 0, Intent(this, TrackingService::class.java).setAction(ACTION_ANNOUNCE_SPEED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, App.CHANNEL_TRACKING)
            .setContentTitle("$speed ${getString(prefs.speedUnit.labelRes)}")
            .setContentText(getString(R.string.current_speed))
            .setSmallIcon(R.drawable.ic_satellite)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_announce_speed, getString(R.string.notification_action_announce_speed), announceSpeedIntent)
        // Attaching the media session to the notification (the documented MediaStyle pattern)
        // is also what makes Android treat this session as a legitimate, currently-active media
        // app for routing hardware media-button/Bluetooth-button events to it in the first
        // place - without it, a session with no visible associated notification is much more
        // likely to be ignored in favor of an actual music app's session.
        mediaSession?.let { session ->
            builder.setStyle(androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(session.sessionToken))
        }
        return builder.build()
    }

    private fun updateNotification() {
        if (!prefs.notificationBarEnabled) return
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        removeLocationUpdates()
        tickerJob?.cancel()
        ttsHelper?.shutdown()
        mediaSession?.isActive = false
        mediaSession?.release()
        NavigationState.clear()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.hespeed.speedometer.action.START"
        const val ACTION_PAUSE = "com.hespeed.speedometer.action.PAUSE"
        const val ACTION_RESUME = "com.hespeed.speedometer.action.RESUME"
        const val ACTION_STOP = "com.hespeed.speedometer.action.STOP"
        const val ACTION_ANNOUNCE_SPEED = "com.hespeed.speedometer.action.ANNOUNCE_SPEED"
        private const val NOTIFICATION_ID = 42
        private const val STREET_CHECK_INTERVAL_MS = 20_000L
        // 20 km/h, converted to m/s - a fixed, unit-independent floor regardless of the
        // driver's chosen display unit (km/h, mph or knots).
        private const val MIN_RECORD_ANNOUNCE_SPEED_MPS = 20f / 3.6f
        private const val MAX_FAKE_VOLUME = 100
        private const val STREET_CHECK_MIN_DISTANCE_M = 80f
    }
}
