package com.hespeed.speedometer.ui.feedback

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hespeed.speedometer.R
import com.hespeed.speedometer.databinding.ActivityFeedbackBinding

class FeedbackActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFeedbackBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFeedbackBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.toolbarTitle.setText(R.string.feedback_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }

        binding.feedbackSendButton.setOnClickListener {
            val body = binding.feedbackInput.text.toString()
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name) + " - Feedback")
                putExtra(Intent.EXTRA_TEXT, body)
            }
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.feedback_no_client, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
