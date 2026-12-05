package com.hespeed.speedometer.ui.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.FragmentDashboardBinding
import com.hespeed.speedometer.location.TrackingState
import kotlinx.coroutines.launch

class DashboardFragment : Fragment() {

    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = _binding!!
    private lateinit var prefs: Prefs

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        prefs = Prefs(requireContext())
        binding.gaugeView.setMax(prefs.speedUnit.gaugeMax)
        binding.gaugeView.accentColor = prefs.themeColor
        binding.gaugeSpeedUnit.setText(prefs.speedUnit.labelRes)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.snapshot.collect { snapshot ->
                    val display = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps)
                    binding.gaugeView.setSpeed(display)
                    binding.gaugeSpeedValue.text = display.toInt().toString()
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
