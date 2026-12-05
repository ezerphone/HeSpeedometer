package com.hespeed.speedometer.ui.main

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.tabs.TabLayoutMediator
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.VehicleType
import com.hespeed.speedometer.databinding.ActivityMainBinding
import com.hespeed.speedometer.location.TrackingService
import com.hespeed.speedometer.location.TrackingState
import com.hespeed.speedometer.location.TripRunState
import com.hespeed.speedometer.overlay.OverlayService
import com.hespeed.speedometer.ui.history.HistoryListActivity
import com.hespeed.speedometer.ui.hud.HudActivity
import com.hespeed.speedometer.ui.permission.PermissionActivity
import com.hespeed.speedometer.ui.settings.SettingsActivity
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private var overlayRunning = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Returning from the onboarding permission flow; nothing special to do, the
        // tracking state collectors below will simply reflect reality.
    }

    private val overlayPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) toggleFloatingWindow(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        binding.mainPager.adapter = MainPagerAdapter(this)
        val titles = listOf(R.string.tab_dashboard, R.string.tab_digital, R.string.tab_map)
        TabLayoutMediator(binding.mainTabs, binding.mainPager) { tab, position ->
            tab.text = getString(titles[position])
        }.attach()

        applyKeepScreenOn()
        setupVehicleButtons()
        setupTripControls()
        setupBottomNav()
        observeState()
        ensureLocationPermission()
    }

    override fun onResume() {
        super.onResume()
        applyKeepScreenOn()
        highlightVehicle(prefs.vehicleType)
        binding.btnStartPause.backgroundTintList = android.content.res.ColorStateList.valueOf(prefs.themeColor)
    }

    private fun applyKeepScreenOn() {
        if (prefs.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun ensureLocationPermission() {
        val granted = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permissionLauncher.launch(Intent(this, PermissionActivity::class.java))
        }
    }

    private fun setupVehicleButtons() {
        val buttons = mapOf(
            VehicleType.CAR to binding.vehicleCar,
            VehicleType.MOTORCYCLE to binding.vehicleMotorcycle,
            VehicleType.BICYCLE to binding.vehicleBicycle,
            VehicleType.WALKING to binding.vehicleWalking
        )
        buttons.forEach { (type, button) ->
            button.setOnClickListener {
                prefs.vehicleType = type
                highlightVehicle(type)
            }
        }
        highlightVehicle(prefs.vehicleType)
    }

    private fun highlightVehicle(selected: VehicleType) {
        val buttons = mapOf(
            VehicleType.CAR to binding.vehicleCar,
            VehicleType.MOTORCYCLE to binding.vehicleMotorcycle,
            VehicleType.BICYCLE to binding.vehicleBicycle,
            VehicleType.WALKING to binding.vehicleWalking
        )
        buttons.forEach { (type, button) ->
            button.alpha = if (type == selected) 1.0f else 0.4f
        }
    }

    private fun setupTripControls() {
        binding.btnStartPause.setOnClickListener {
            val granted = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ensureLocationPermission()
                return@setOnClickListener
            }
            when (TrackingState.snapshot.value.runState) {
                TripRunState.IDLE -> sendServiceAction(TrackingService.ACTION_START)
                TripRunState.RUNNING -> sendServiceAction(TrackingService.ACTION_PAUSE)
                TripRunState.PAUSED -> sendServiceAction(TrackingService.ACTION_RESUME)
            }
        }
        binding.btnStop.setOnClickListener {
            sendServiceAction(TrackingService.ACTION_STOP)
            Toast.makeText(this, R.string.trip_saved, Toast.LENGTH_SHORT).show()
        }
        binding.btnReset.setOnClickListener {
            if (TrackingState.snapshot.value.runState == TripRunState.IDLE) {
                TrackingState.reset()
            }
        }
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, TrackingService::class.java).setAction(action)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun setupBottomNav() {
        binding.navHistory.setOnClickListener { startActivity(Intent(this, HistoryListActivity::class.java)) }
        binding.navSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.navHud.setOnClickListener { startActivity(Intent(this, HudActivity::class.java)) }
        binding.navWindow.setOnClickListener {
            if (!overlayRunning) {
                if (Settings.canDrawOverlays(this)) {
                    toggleFloatingWindow(true)
                } else {
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    overlayPermissionLauncher.launch(intent)
                }
            } else {
                toggleFloatingWindow(false)
            }
        }
    }

    private fun toggleFloatingWindow(enable: Boolean) {
        overlayRunning = enable
        prefs.floatingWindowEnabled = enable
        val intent = Intent(this, OverlayService::class.java)
        if (enable) startService(intent) else stopService(intent)
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.allTimeMaxSpeedMps.collect { allTimeMps ->
                    val unit = prefs.speedUnit
                    binding.allTimeRecordValue.text = getString(
                        R.string.all_time_record_format,
                        unit.fromMetersPerSecond(allTimeMps).toInt(),
                        getString(unit.labelRes)
                    )
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    val unit = prefs.speedUnit
                    binding.distanceValue.text = "%.1f".format(unit.distanceFromMeters(snapshot.distanceMeters))
                    binding.avgSpeedValue.text = unit.fromMetersPerSecond(snapshot.avgSpeedMps).toInt().toString()
                    binding.maxSpeedValue.text = unit.fromMetersPerSecond(snapshot.maxSpeedMps).toInt().toString()
                    binding.durationValue.text = formatDuration(snapshot.elapsedMillis)

                    binding.gpsStatusText.setText(
                        when (snapshot.gpsSignal) {
                            com.hespeed.speedometer.location.GpsSignal.SEARCHING -> R.string.gps_searching
                            com.hespeed.speedometer.location.GpsSignal.WEAK -> R.string.gps_weak
                            com.hespeed.speedometer.location.GpsSignal.MODERATE -> R.string.gps_moderate
                            com.hespeed.speedometer.location.GpsSignal.STRONG -> R.string.gps_strong
                        }
                    )
                    if (snapshot.latitude != null && snapshot.longitude != null) {
                        binding.latLongText.text = getString(
                            R.string.lat_long_format,
                            "%.4f".format(snapshot.latitude),
                            "%.4f".format(snapshot.longitude)
                        )
                    }

                    when (snapshot.runState) {
                        TripRunState.IDLE -> {
                            binding.btnStartPause.setText(R.string.start)
                            binding.btnStop.isEnabled = false
                        }
                        TripRunState.RUNNING -> {
                            binding.btnStartPause.setText(R.string.pause)
                            binding.btnStop.isEnabled = true
                        }
                        TripRunState.PAUSED -> {
                            binding.btnStartPause.setText(R.string.resume)
                            binding.btnStop.isEnabled = true
                        }
                    }
                }
            }
        }
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(millis)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d".format(minutes, seconds)
    }
}
