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
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.hespeed.speedometer.App
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.db.AppDatabase
import com.hespeed.speedometer.data.db.RoutePoint
import com.hespeed.speedometer.data.db.Trip
import com.hespeed.speedometer.ui.main.MainActivity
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

    private val locationListener = LocationListener { location -> onLocation(location) }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        prefs = Prefs(this)
        ttsHelper = TtsHelper(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startTrip()
            ACTION_PAUSE -> pauseTrip()
            ACTION_RESUME -> resumeTrip()
            ACTION_STOP -> stopTrip()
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
        TrackingState.update { it.copy(runState = TripRunState.RUNNING, vehicleOrdinal = prefs.vehicleType.ordinal) }

        startForeground(NOTIFICATION_ID, buildNotification())
        requestLocationUpdates()
        startTicker()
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
        updateNotification()
        SpeedAppWidgetProvider.pushUpdate(applicationContext)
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
     * announcements for a speed the driver wouldn't even see change on screen.
     */
    private fun announceNewRecord(previousMaxMps: Float, newMaxMps: Float, isAllTimeRecord: Boolean) {
        if (!prefs.recordVoiceAlertEnabled) return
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
        return NotificationCompat.Builder(this, App.CHANNEL_TRACKING)
            .setContentTitle("$speed ${getString(prefs.speedUnit.labelRes)}")
            .setContentText(getString(R.string.current_speed))
            .setSmallIcon(R.drawable.ic_satellite)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .build()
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
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.hespeed.speedometer.action.START"
        const val ACTION_PAUSE = "com.hespeed.speedometer.action.PAUSE"
        const val ACTION_RESUME = "com.hespeed.speedometer.action.RESUME"
        const val ACTION_STOP = "com.hespeed.speedometer.action.STOP"
        private const val NOTIFICATION_ID = 42
    }
}
