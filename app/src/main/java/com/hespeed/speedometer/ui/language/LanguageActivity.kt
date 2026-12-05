package com.hespeed.speedometer.ui.language

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.databinding.ActivityLanguageBinding

class LanguageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLanguageBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLanguageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.toolbarTitle.setText(R.string.language_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }

        binding.langHebrewRow.setOnClickListener { applyLanguage("he") }
        binding.langEnglishRow.setOnClickListener { applyLanguage("en") }
    }

    private fun applyLanguage(code: String) {
        Prefs(this).appLanguage = code
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(code))
        finish()
    }
}
