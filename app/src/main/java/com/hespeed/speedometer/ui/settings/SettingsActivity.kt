package com.hespeed.speedometer.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.hespeed.speedometer.BuildConfig
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.SpeedUnit
import com.hespeed.speedometer.data.VehicleType
import com.hespeed.speedometer.databinding.ActivitySettingsBinding
import com.hespeed.speedometer.ui.about.AboutActivity
import com.hespeed.speedometer.ui.feedback.FeedbackActivity
import com.hespeed.speedometer.ui.language.LanguageActivity

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        binding.toolbar.toolbarTitle.setText(R.string.settings_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }

        binding.headerGeneral.sectionHeaderText.setText(R.string.settings_section_general)
        binding.headerSpeed.sectionHeaderText.setText(R.string.settings_section_speed)
        binding.headerBackground.sectionHeaderText.setText(R.string.settings_section_background)
        binding.headerAbout.sectionHeaderText.setText(R.string.settings_section_about)

        setupSpeedUnitRow()
        setupVehicleTypeRow()
        setupThemeColorRow()
        setupLanguageRow()
        setupKeepScreenOnRow()
        setupNavRotationRow()
        setupHeadsetControlRow()
        setupVolumeKeyAnnounceRow()
        setupNavVoiceRow()
        setupEtaNavigationRow()
        setupSpeedLimitRows()
        setupVoiceAlertRow()
        setupRecordVoiceAlertRow()
        setupStreetAnnounceRow()
        setupFloatingWindowRow()
        setupNotificationBarRow()
        setupBatteryOptimizationRow()
        setupFeedbackRow()
        setupAboutRow()
    }

    private fun setupSpeedUnitRow() {
        binding.rowSpeedUnit.rowTitle.setText(R.string.settings_speed_unit)
        binding.rowSpeedUnit.rowValue.visibility = android.view.View.VISIBLE
        refreshSpeedUnitValue()
        binding.rowSpeedUnit.root.setOnClickListener {
            val units = SpeedUnit.values()
            val labels = units.map { getString(it.labelRes) }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(R.string.settings_speed_unit)
                .setItems(labels) { _, index ->
                    prefs.speedUnit = units[index]
                    refreshSpeedUnitValue()
                }
                .show()
        }
    }

    private fun refreshSpeedUnitValue() {
        binding.rowSpeedUnit.rowValue.setText(prefs.speedUnit.labelRes)
    }

    private fun setupVehicleTypeRow() {
        binding.rowVehicleType.rowTitle.setText(R.string.settings_vehicle_type)
        binding.rowVehicleType.rowValue.visibility = android.view.View.VISIBLE
        refreshVehicleValue()
        binding.rowVehicleType.root.setOnClickListener {
            val types = VehicleType.values()
            val labels = types.map { getString(it.labelRes) }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(R.string.settings_vehicle_type)
                .setItems(labels) { _, index ->
                    prefs.vehicleType = types[index]
                    refreshVehicleValue()
                }
                .show()
        }
    }

    private fun refreshVehicleValue() {
        binding.rowVehicleType.rowValue.setText(prefs.vehicleType.labelRes)
    }

    private fun setupThemeColorRow() {
        binding.rowThemeColor.rowTitle.setText(R.string.settings_theme_color)
        binding.rowThemeColor.root.setOnClickListener {
            val colors = resources.getStringArray(R.array.theme_color_values).map { android.graphics.Color.parseColor(it) }
            val grid = GridLayout(this).apply {
                columnCount = 3
                setPadding(32, 32, 32, 32)
            }
            val dialog = AlertDialog.Builder(this).setTitle(R.string.settings_theme_color).setView(grid).create()
            colors.forEach { color ->
                val swatch = android.widget.FrameLayout(this).apply {
                    layoutParams = GridLayout.LayoutParams().apply { width = 120; height = 120; setMargins(12, 12, 12, 12) }
                    setBackgroundColor(color)
                    setOnClickListener {
                        prefs.themeColor = color
                        dialog.dismiss()
                    }
                }
                grid.addView(swatch)
            }
            dialog.show()
        }
    }

    private fun setupLanguageRow() {
        binding.rowLanguage.rowTitle.setText(R.string.settings_language)
        binding.rowLanguage.rowValue.visibility = android.view.View.VISIBLE
        binding.rowLanguage.rowValue.text = if (prefs.appLanguage == "he") getString(R.string.language_he) else getString(R.string.language_en)
        binding.rowLanguage.root.setOnClickListener {
            startActivity(Intent(this, LanguageActivity::class.java))
        }
    }

    private fun setupKeepScreenOnRow() {
        binding.rowKeepScreenOn.rowTitle.setText(R.string.settings_keep_screen_on)
        binding.rowKeepScreenOn.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowKeepScreenOn.rowSwitch.isChecked = prefs.keepScreenOn
        binding.rowKeepScreenOn.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.keepScreenOn = checked }
        binding.rowKeepScreenOn.root.setOnClickListener { binding.rowKeepScreenOn.rowSwitch.toggle() }
    }

    private fun setupNavRotationRow() {
        binding.rowNavRotation.rowTitle.setText(R.string.settings_nav_rotation)
        binding.rowNavRotation.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowNavRotation.rowSwitch.isChecked = prefs.navigationRotationEnabled
        binding.rowNavRotation.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.navigationRotationEnabled = checked }
        binding.rowNavRotation.root.setOnClickListener { binding.rowNavRotation.rowSwitch.toggle() }
    }

    private fun setupHeadsetControlRow() {
        binding.rowHeadsetControl.rowTitle.setText(R.string.settings_headset_control)
        binding.rowHeadsetControl.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowHeadsetControl.rowSwitch.isChecked = prefs.headsetControlEnabled
        binding.rowHeadsetControl.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.headsetControlEnabled = checked }
        binding.rowHeadsetControl.root.setOnClickListener { binding.rowHeadsetControl.rowSwitch.toggle() }
    }

    private fun setupVolumeKeyAnnounceRow() {
        binding.rowVolumeKeyAnnounce.rowTitle.setText(R.string.settings_volume_key_announce)
        binding.rowVolumeKeyAnnounce.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowVolumeKeyAnnounce.rowSwitch.isChecked = prefs.volumeKeyAnnounceEnabled
        binding.rowVolumeKeyAnnounce.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.volumeKeyAnnounceEnabled = checked }
        binding.rowVolumeKeyAnnounce.root.setOnClickListener { binding.rowVolumeKeyAnnounce.rowSwitch.toggle() }
    }

    private fun setupNavVoiceRow() {
        binding.rowNavVoice.rowTitle.setText(R.string.settings_nav_voice)
        binding.rowNavVoice.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowNavVoice.rowSwitch.isChecked = prefs.navVoiceGuidanceEnabled
        binding.rowNavVoice.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.navVoiceGuidanceEnabled = checked }
        binding.rowNavVoice.root.setOnClickListener { binding.rowNavVoice.rowSwitch.toggle() }
    }

    private fun setupEtaNavigationRow() {
        binding.rowEtaNavigation.rowTitle.setText(R.string.settings_eta_navigation)
        binding.rowEtaNavigation.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowEtaNavigation.rowSwitch.isChecked = prefs.etaNavigationEnabled
        binding.rowEtaNavigation.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.etaNavigationEnabled = checked }
        binding.rowEtaNavigation.root.setOnClickListener { binding.rowEtaNavigation.rowSwitch.toggle() }
    }

    private fun setupSpeedLimitRows() {
        binding.rowSpeedLimitEnable.rowTitle.setText(R.string.settings_speed_limit_enable)
        binding.rowSpeedLimitEnable.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowSpeedLimitEnable.rowSwitch.isChecked = prefs.speedLimitEnabled
        binding.rowSpeedLimitEnable.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.speedLimitEnabled = checked }
        binding.rowSpeedLimitEnable.root.setOnClickListener { binding.rowSpeedLimitEnable.rowSwitch.toggle() }

        binding.rowSpeedLimitValue.rowTitle.setText(R.string.settings_speed_limit_value)
        binding.rowSpeedLimitValue.rowValue.visibility = android.view.View.VISIBLE
        refreshSpeedLimitValue()
        binding.rowSpeedLimitValue.root.setOnClickListener {
            val input = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(prefs.speedUnit.fromMetersPerSecond(prefs.speedLimitKmh / 3.6f).toInt().toString())
            }
            val container = LinearLayout(this).apply {
                setPadding(48, 24, 48, 0)
                addView(input)
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.settings_speed_limit_value)
                .setView(container)
                .setPositiveButton(R.string.save) { _, _ ->
                    val entered = input.text.toString().toFloatOrNull() ?: return@setPositiveButton
                    // stored internally as km/h regardless of display unit
                    val kmh = when (prefs.speedUnit) {
                        SpeedUnit.KMH -> entered
                        SpeedUnit.MPH -> entered / 0.6213712f
                        SpeedUnit.KNOT -> entered / 0.5399568f
                    }
                    prefs.speedLimitKmh = kmh
                    refreshSpeedLimitValue()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun refreshSpeedLimitValue() {
        val display = prefs.speedUnit.fromMetersPerSecond(prefs.speedLimitKmh / 3.6f).toInt()
        binding.rowSpeedLimitValue.rowValue.text = "$display ${getString(prefs.speedUnit.labelRes)}"
    }

    private fun setupVoiceAlertRow() {
        binding.rowVoiceAlert.rowTitle.setText(R.string.settings_voice_alert)
        binding.rowVoiceAlert.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowVoiceAlert.rowSwitch.isChecked = prefs.voiceAlertEnabled
        binding.rowVoiceAlert.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.voiceAlertEnabled = checked }
        binding.rowVoiceAlert.root.setOnClickListener { binding.rowVoiceAlert.rowSwitch.toggle() }
    }

    private fun setupRecordVoiceAlertRow() {
        binding.rowRecordVoiceAlert.rowTitle.setText(R.string.settings_record_voice_alert)
        binding.rowRecordVoiceAlert.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowRecordVoiceAlert.rowSwitch.isChecked = prefs.recordVoiceAlertEnabled
        binding.rowRecordVoiceAlert.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.recordVoiceAlertEnabled = checked }
        binding.rowRecordVoiceAlert.root.setOnClickListener { binding.rowRecordVoiceAlert.rowSwitch.toggle() }
    }

    private fun setupStreetAnnounceRow() {
        binding.rowStreetAnnounce.rowTitle.setText(R.string.settings_street_announce)
        binding.rowStreetAnnounce.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowStreetAnnounce.rowSwitch.isChecked = prefs.streetNameAnnounceEnabled
        binding.rowStreetAnnounce.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.streetNameAnnounceEnabled = checked }
        binding.rowStreetAnnounce.root.setOnClickListener { binding.rowStreetAnnounce.rowSwitch.toggle() }
    }

    private fun setupFloatingWindowRow() {
        binding.rowFloatingWindow.rowTitle.setText(R.string.settings_floating_window_enable)
        binding.rowFloatingWindow.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowFloatingWindow.rowSwitch.isChecked = prefs.floatingWindowEnabled
        binding.rowFloatingWindow.rowSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked && !Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                binding.rowFloatingWindow.rowSwitch.isChecked = false
            } else {
                prefs.floatingWindowEnabled = checked
            }
        }
        binding.rowFloatingWindow.root.setOnClickListener { binding.rowFloatingWindow.rowSwitch.toggle() }
    }

    private fun setupNotificationBarRow() {
        binding.rowNotificationBar.rowTitle.setText(R.string.settings_notification_bar)
        binding.rowNotificationBar.rowSwitch.visibility = android.view.View.VISIBLE
        binding.rowNotificationBar.rowSwitch.isChecked = prefs.notificationBarEnabled
        binding.rowNotificationBar.rowSwitch.setOnCheckedChangeListener { _, checked -> prefs.notificationBarEnabled = checked }
        binding.rowNotificationBar.root.setOnClickListener { binding.rowNotificationBar.rowSwitch.toggle() }
    }

    private fun setupBatteryOptimizationRow() {
        binding.rowBatteryOptimization.rowTitle.setText(R.string.settings_battery_optimization)
        binding.rowBatteryOptimization.rowSubtitle.visibility = android.view.View.VISIBLE
        binding.rowBatteryOptimization.rowSubtitle.setText(R.string.settings_battery_optimization_desc)
        binding.rowBatteryOptimization.root.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }
            }
        }
    }

    private fun setupFeedbackRow() {
        binding.rowFeedback.rowTitle.setText(R.string.settings_feedback)
        binding.rowFeedback.root.setOnClickListener { startActivity(Intent(this, FeedbackActivity::class.java)) }
    }

    private fun setupAboutRow() {
        binding.rowAbout.rowTitle.setText(R.string.settings_about)
        binding.rowAbout.rowValue.visibility = android.view.View.VISIBLE
        binding.rowAbout.rowValue.text = getString(R.string.settings_version, BuildConfig.VERSION_NAME)
        binding.rowAbout.root.setOnClickListener { startActivity(Intent(this, AboutActivity::class.java)) }
    }
}
