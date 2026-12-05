package com.hespeed.speedometer.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Thin wrapper so the rest of the app doesn't deal with TTS init lifecycle directly. */
class TtsHelper(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastSpokenAt = 0L

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                val locale = Locale.getDefault()
                tts?.let { engine ->
                    if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                        engine.language = locale
                    }
                }
            }
        }
    }

    /** Speak, but never more often than once every 10 seconds, to avoid nagging the driver. */
    fun speakThrottled(text: String) {
        val now = System.currentTimeMillis()
        if (!ready || now - lastSpokenAt < 10_000) return
        lastSpokenAt = now
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "overspeed")
    }

    /**
     * Speak immediately, without the 10-second throttle. Used for rare, one-off events
     * (such as a new top-speed record) where every occurrence should be announced.
     * Queued rather than flushed so it doesn't cut off a warning already being spoken.
     */
    fun speakNow(text: String) {
        if (!ready) return
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "record")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
