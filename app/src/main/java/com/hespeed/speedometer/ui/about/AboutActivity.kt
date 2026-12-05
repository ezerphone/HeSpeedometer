package com.hespeed.speedometer.ui.about

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.hespeed.speedometer.BuildConfig
import com.hespeed.speedometer.R
import com.hespeed.speedometer.databinding.ActivityAboutBinding

class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.toolbarTitle.setText(R.string.about_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }
        binding.aboutVersion.text = getString(R.string.settings_version, BuildConfig.VERSION_NAME)

        binding.aboutSourceLink.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)))
        }
    }

    companion object {
        // TODO: replace with your repository's URL once published.
        private const val GITHUB_URL = "https://github.com/ezerphone/HeSpeedometer"
    }
}
