package com.hespeed.speedometer.ui.permission

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hespeed.speedometer.R
import com.hespeed.speedometer.databinding.ActivityPermissionBinding

/**
 * A short, sequential onboarding flow: foreground location, then (where applicable)
 * background location and the notification permission. Each step can be granted or skipped;
 * skipping just means the matching feature won't work until the user turns it on later
 * from Settings.
 */
class PermissionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionBinding

    private enum class Step { LOCATION, BACKGROUND_LOCATION, NOTIFICATIONS, DONE }
    private var currentStep = Step.LOCATION

    private val locationLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        advance()
    }
    private val singlePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        advance()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPermissionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        currentStep = firstNeededStep()
        renderStep()

        binding.permissionGrantButton.setOnClickListener { requestForCurrentStep() }
        binding.permissionLaterButton.setOnClickListener { advance() }
    }

    private fun firstNeededStep(): Step {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) return Step.LOCATION
        if (needsBackgroundLocationStep()) return Step.BACKGROUND_LOCATION
        if (needsNotificationStep()) return Step.NOTIFICATIONS
        return Step.DONE
    }

    private fun needsBackgroundLocationStep(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    private fun needsNotificationStep(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun advance() {
        currentStep = when (currentStep) {
            Step.LOCATION -> if (needsBackgroundLocationStep()) Step.BACKGROUND_LOCATION
                else if (needsNotificationStep()) Step.NOTIFICATIONS else Step.DONE
            Step.BACKGROUND_LOCATION -> if (needsNotificationStep()) Step.NOTIFICATIONS else Step.DONE
            Step.NOTIFICATIONS -> Step.DONE
            Step.DONE -> Step.DONE
        }
        if (currentStep == Step.DONE) {
            finish()
        } else {
            renderStep()
        }
    }

    private fun renderStep() {
        when (currentStep) {
            Step.LOCATION -> {
                binding.permissionTitle.setText(R.string.permission_location_title)
                binding.permissionDesc.setText(R.string.permission_location_desc)
            }
            Step.BACKGROUND_LOCATION -> {
                binding.permissionTitle.setText(R.string.permission_background_location_title)
                binding.permissionDesc.setText(R.string.permission_background_location_desc)
            }
            Step.NOTIFICATIONS -> {
                binding.permissionTitle.setText(R.string.permission_notification_title)
                binding.permissionDesc.setText(R.string.permission_notification_desc)
            }
            Step.DONE -> finish()
        }
    }

    private fun requestForCurrentStep() {
        when (currentStep) {
            Step.LOCATION -> locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            Step.BACKGROUND_LOCATION -> singlePermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            Step.NOTIFICATIONS -> singlePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            Step.DONE -> finish()
        }
    }
}
