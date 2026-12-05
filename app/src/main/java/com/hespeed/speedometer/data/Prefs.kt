package com.hespeed.speedometer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Thin wrapper around SharedPreferences for every user-configurable setting. */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("hespeed_prefs", Context.MODE_PRIVATE)

    var speedUnit: SpeedUnit
        get() = SpeedUnit.fromOrdinalSafe(sp.getInt(KEY_SPEED_UNIT, SpeedUnit.KMH.ordinal))
        set(value) = sp.edit { putInt(KEY_SPEED_UNIT, value.ordinal) }

    var vehicleType: VehicleType
        get() = VehicleType.fromOrdinalSafe(sp.getInt(KEY_VEHICLE, VehicleType.CAR.ordinal))
        set(value) = sp.edit { putInt(KEY_VEHICLE, value.ordinal) }

    var themeColor: Int
        get() = sp.getInt(KEY_THEME_COLOR, 0xFF1E88E5.toInt())
        set(value) = sp.edit { putInt(KEY_THEME_COLOR, value) }

    var keepScreenOn: Boolean
        get() = sp.getBoolean(KEY_KEEP_SCREEN_ON, true)
        set(value) = sp.edit { putBoolean(KEY_KEEP_SCREEN_ON, value) }

    /** Speed limit is always stored in km/h internally, converted for display. */
    var speedLimitEnabled: Boolean
        get() = sp.getBoolean(KEY_LIMIT_ENABLED, false)
        set(value) = sp.edit { putBoolean(KEY_LIMIT_ENABLED, value) }

    var speedLimitKmh: Float
        get() = sp.getFloat(KEY_LIMIT_VALUE, 100f)
        set(value) = sp.edit { putFloat(KEY_LIMIT_VALUE, value) }

    var voiceAlertEnabled: Boolean
        get() = sp.getBoolean(KEY_VOICE_ALERT, true)
        set(value) = sp.edit { putBoolean(KEY_VOICE_ALERT, value) }

    /** Announce out loud every time a trip's top speed is beaten by a new reading. */
    var recordVoiceAlertEnabled: Boolean
        get() = sp.getBoolean(KEY_RECORD_VOICE_ALERT, true)
        set(value) = sp.edit { putBoolean(KEY_RECORD_VOICE_ALERT, value) }

    /** Announce the street name out loud (TTS) whenever the driver enters a new street,
     * like a turn-by-turn nav app. Off by default: it needs network access for reverse
     * geocoding and isn't something everyone wants spoken constantly. */
    var streetNameAnnounceEnabled: Boolean
        get() = sp.getBoolean(KEY_STREET_ANNOUNCE, false)
        set(value) = sp.edit { putBoolean(KEY_STREET_ANNOUNCE, value) }

    /** Lets a headset/earbud's play-pause button pause/resume the current trip, so the
     * driver doesn't need to touch the phone. Only works while a trip is running or paused
     * (i.e. the tracking service is alive) - it can't start a brand new trip from idle. */
    var headsetControlEnabled: Boolean
        get() = sp.getBoolean(KEY_HEADSET_CONTROL, true)
        set(value) = sp.edit { putBoolean(KEY_HEADSET_CONTROL, value) }

    /** While navigating, say the updated arrival time out loud whenever it shifts by a
     * minute or more. */
    var etaNavigationEnabled: Boolean
        get() = sp.getBoolean(KEY_ETA_NAVIGATION, true)
        set(value) = sp.edit { putBoolean(KEY_ETA_NAVIGATION, value) }

    /** Spoken turn-by-turn instructions while navigating (also toggled by the mute button
     * on the navigation screen). */
    var navVoiceGuidanceEnabled: Boolean
        get() = sp.getBoolean(KEY_NAV_VOICE, true)
        set(value) = sp.edit { putBoolean(KEY_NAV_VOICE, value) }

    /** The phone's volume-up key (and a headset's, when it sends it as a key press) announces
     * the speed during a trip. While on, those keys don't change the volume during a trip. */
    var volumeKeyAnnounceEnabled: Boolean
        get() = sp.getBoolean(KEY_VOLUME_KEY_ANNOUNCE, true)
        set(value) = sp.edit { putBoolean(KEY_VOLUME_KEY_ANNOUNCE, value) }

    /**
     * The highest speed (m/s) ever recorded across every trip, kept here rather than in a
     * single trip's row so it survives trips being deleted and never resets when a new
     * trip starts (unlike [com.hespeed.speedometer.data.db.Trip.maxSpeedMps], which is per trip).
     */
    var allTimeMaxSpeedMps: Float
        get() = sp.getFloat(KEY_ALL_TIME_MAX_SPEED, 0f)
        set(value) = sp.edit { putFloat(KEY_ALL_TIME_MAX_SPEED, value) }

    var floatingWindowEnabled: Boolean
        get() = sp.getBoolean(KEY_FLOATING_WINDOW, false)
        set(value) = sp.edit { putBoolean(KEY_FLOATING_WINDOW, value) }

    var notificationBarEnabled: Boolean
        get() = sp.getBoolean(KEY_NOTIFICATION_BAR, true)
        set(value) = sp.edit { putBoolean(KEY_NOTIFICATION_BAR, value) }

    /** "Navigation mode": rotates the live map to always face the direction of travel, like
     * a turn-by-turn app, instead of staying north-up. */
    var navigationRotationEnabled: Boolean
        get() = sp.getBoolean(KEY_NAV_ROTATION, true)
        set(value) = sp.edit { putBoolean(KEY_NAV_ROTATION, value) }

    var appLanguage: String
        get() = sp.getString(KEY_LANGUAGE, "he") ?: "he"
        set(value) = sp.edit { putString(KEY_LANGUAGE, value) }

    companion object {
        private const val KEY_SPEED_UNIT = "speed_unit"
        private const val KEY_VEHICLE = "vehicle_type"
        private const val KEY_THEME_COLOR = "theme_color"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_LIMIT_ENABLED = "limit_enabled"
        private const val KEY_LIMIT_VALUE = "limit_value_kmh"
        private const val KEY_VOICE_ALERT = "voice_alert"
        private const val KEY_RECORD_VOICE_ALERT = "record_voice_alert"
        private const val KEY_ALL_TIME_MAX_SPEED = "all_time_max_speed_mps"
        private const val KEY_STREET_ANNOUNCE = "street_name_announce_enabled"
        private const val KEY_HEADSET_CONTROL = "headset_control_enabled"
        private const val KEY_ETA_NAVIGATION = "eta_navigation_enabled"
        private const val KEY_NAV_VOICE = "nav_voice_guidance_enabled"
        private const val KEY_VOLUME_KEY_ANNOUNCE = "volume_key_announce_enabled"
        private const val KEY_FLOATING_WINDOW = "floating_window"
        private const val KEY_NOTIFICATION_BAR = "notification_bar"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_NAV_ROTATION = "nav_rotation_enabled"
    }
}
