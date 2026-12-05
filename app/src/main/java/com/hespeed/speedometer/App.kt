package com.hespeed.speedometer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.location.TrackingState

class App : Application() {

    companion object {
        const val CHANNEL_TRACKING = "tracking"
        const val CHANNEL_ALERTS = "alerts"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        // Load the cross-trip speed record once at process start so it's available
        // immediately, before any trip is started.
        TrackingState.seedAllTimeRecord(Prefs(this).allTimeMaxSpeedMps)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_TRACKING,
                    "מעקב מהירות",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    "התראות חריגת מהירות",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
    }
}
