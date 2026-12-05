package com.hespeed.speedometer.ui.hud

import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.ActivityHudBinding
import com.hespeed.speedometer.location.TrackingState
import kotlinx.coroutines.launch

/** Full-screen mirrored speed display meant to be reflected off the windshield. */
class HudActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHudBinding
    private var mirrored = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityHudBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = Prefs(this)
        binding.hudSpeedUnit.setText(prefs.speedUnit.labelRes)
        applyMirror()

        binding.root.setOnClickListener {
            mirrored = !mirrored
            applyMirror()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    val display = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps)
                    binding.hudSpeedValue.text = display.toInt().toString()
                }
            }
        }
    }

    private fun applyMirror() {
        binding.hudContent.scaleX = if (mirrored) -1f else 1f
    }
}
