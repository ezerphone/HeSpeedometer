package com.hespeed.speedometer.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Thin wrapper so the rest of the app doesn't deal with TTS init lifecycle directly. */
class TtsHelper(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastSpokenAt = 0L

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // Counts utterances currently in flight so overlapping speak() calls don't release audio
    // focus (and let music jump back to full volume) while an earlier one is still playing.
    private val activeUtterances = AtomicInteger(0)

    private val duckingFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setOnAudioFocusChangeListener { /* no-op: we only ever request a transient, ducking focus */ }
        .build()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                val locale = Locale.getDefault()
                tts?.let { engine ->
                    if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                        engine.language = locale
                    }
                    // Releases ducking the moment speech actually finishes (or fails to
                    // start), rather than guessing a fixed delay.
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            releaseDuckingFocus()
                        }

                        @Suppress("DEPRECATION")
                        override fun onError(utteranceId: String?) {
                            releaseDuckingFocus()
                        }
                    })
                }
            }
        }
    }

    /** Lowers (ducks) any other app's music/audio for as long as we're speaking, so the
     * announcement can actually be heard over background music. */
    private fun requestDuckingFocus() {
        if (activeUtterances.getAndIncrement() == 0) {
            audioManager.requestAudioFocus(duckingFocusRequest)
        }
    }

    private fun releaseDuckingFocus() {
        if (activeUtterances.updateAndGet { (it - 1).coerceAtLeast(0) } == 0) {
            audioManager.abandonAudioFocusRequest(duckingFocusRequest)
        }
    }

    /** Speak, but never more often than once every 10 seconds, to avoid nagging the driver. */
    fun speakThrottled(text: String) {
        val now = System.currentTimeMillis()
        if (!ready || now - lastSpokenAt < 10_000) return
        lastSpokenAt = now
        requestDuckingFocus()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "overspeed")
    }

    /**
     * Speak immediately, without the 10-second throttle. Used for rare, one-off events
     * (such as a new top-speed record) where every occurrence should be announced.
     * Queued rather than flushed so it doesn't cut off a warning already being spoken.
     */
    fun speakNow(text: String) {
        if (!ready) return
        requestDuckingFocus()
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "record")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        audioManager.abandonAudioFocusRequest(duckingFocusRequest)
    }
}
