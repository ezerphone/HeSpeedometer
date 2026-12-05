package com.hespeed.speedometer.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

/**
 * Speaks announcements, lowering (ducking) any music while speaking.
 *
 * Speech is rendered to a file and played by this app's own [MediaPlayer] rather than by the
 * TTS engine directly. That matters for headset buttons: Android sends media-button presses
 * to the app that most recently played audio. When the TTS engine plays the speech itself,
 * the audio counts as the engine's, so the presses never reach this app. Playing it here
 * (plus a tiny silent clip via [primeMediaButtons] when a trip starts) makes this app the
 * target. If rendering to a file fails, falls back to letting the engine speak directly.
 *
 * All queue handling runs on the main thread.
 */
class TtsHelper(context: Context) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastThrottledAt = 0L

    private val queue = ArrayDeque<String>()
    private var busy = false
    private var currentId: String? = null
    private var currentText: String? = null
    private var counter = 0
    private var player: MediaPlayer? = null
    private var hasFocus = false

    private val playbackAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setOnAudioFocusChangeListener { }
        .build()

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}

        override fun onDone(utteranceId: String?) {
            main.post {
                if (utteranceId == null || utteranceId != currentId) return@post
                if (utteranceId.startsWith(DIRECT_PREFIX)) playNext() else playFile(fileFor(utteranceId))
            }
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onError(utteranceId: String?) {
            main.post {
                if (utteranceId == null || utteranceId != currentId) return@post
                if (utteranceId.startsWith(DIRECT_PREFIX)) playNext() else speakDirect(currentText ?: "")
            }
        }
    }

    init {
        tts = TextToSpeech(appContext) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    tts?.let { engine ->
                        val locale = Locale.getDefault()
                        if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) engine.language = locale
                        engine.setOnUtteranceProgressListener(listener)
                    }
                    ready = true
                    if (!busy) playNext()
                }
            }
        }
    }

    /** Repeating alerts (e.g. over the speed limit): at most once every 10 seconds. */
    fun speakThrottled(text: String) {
        val now = System.currentTimeMillis()
        if (now - lastThrottledAt < THROTTLE_MS) return
        lastThrottledAt = now
        enqueue(text, interrupt = false)
    }

    /** One-off announcement, queued after anything already being said. */
    fun speakNow(text: String) = enqueue(text, interrupt = false)

    /** Time-critical announcement (a navigation instruction): cuts off what's being said. */
    fun speakUrgent(text: String) = enqueue(text, interrupt = true)

    private fun enqueue(text: String, interrupt: Boolean) {
        if (text.isBlank()) return
        main.post {
            if (interrupt) {
                queue.clear()
                stopCurrent()
            }
            queue.addLast(text)
            if (!busy) playNext()
        }
    }

    private fun stopCurrent() {
        currentId = null
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        tts?.stop()
        busy = false
    }

    private fun playNext() {
        val engine = tts
        if (!ready || engine == null) return
        val text = queue.removeFirstOrNull()
        if (text == null) {
            busy = false
            currentId = null
            abandonFocus()
            return
        }
        busy = true
        requestFocus()
        val id = "u${counter++}"
        currentId = id
        currentText = text
        val file = fileFor(id)
        val result = runCatching { engine.synthesizeToFile(text, Bundle(), file, id) }.getOrDefault(TextToSpeech.ERROR)
        if (result != TextToSpeech.SUCCESS) speakDirect(text)
    }

    private fun speakDirect(text: String) {
        val id = DIRECT_PREFIX + (counter++)
        currentId = id
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) ?: TextToSpeech.ERROR
        if (result != TextToSpeech.SUCCESS) playNext()
    }

    private fun playFile(file: File) {
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(playbackAttributes)
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                file.delete()
                playNext()
            }
            mp.setOnErrorListener { p, _, _ ->
                p.release()
                if (player === p) player = null
                speakDirect(currentText ?: "")
                true
            }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            mp.release()
            if (player === mp) player = null
            speakDirect(currentText ?: "")
        }
    }

    /**
     * Plays a fraction of a second of silence through this app, so Android treats it as the
     * app that most recently played audio and routes headset button presses here.
     */
    fun primeMediaButtons() {
        main.post {
            runCatching {
                val file = File(appContext.cacheDir, "silence.wav")
                if (!file.exists()) file.writeBytes(silentWav())
                val mp = MediaPlayer()
                mp.setAudioAttributes(playbackAttributes)
                mp.setDataSource(file.absolutePath)
                mp.setOnCompletionListener { it.release() }
                mp.setOnErrorListener { p, _, _ -> p.release(); true }
                mp.prepare()
                mp.start()
            }
        }
    }

    private fun fileFor(id: String): File {
        val dir = File(appContext.cacheDir, "tts").apply { mkdirs() }
        return File(dir, "$id.wav")
    }

    private fun requestFocus() {
        if (!hasFocus) {
            audioManager.requestAudioFocus(focusRequest)
            hasFocus = true
        }
    }

    private fun abandonFocus() {
        if (hasFocus) {
            audioManager.abandonAudioFocusRequest(focusRequest)
            hasFocus = false
        }
    }

    fun shutdown() {
        main.post {
            queue.clear()
            stopCurrent()
            abandonFocus()
            tts?.shutdown()
            tts = null
            ready = false
        }
    }

    private companion object {
        const val THROTTLE_MS = 10_000L
        const val DIRECT_PREFIX = "direct_"

        /** 0.3 s of 16-bit mono silence at 8 kHz, as a WAV file. */
        fun silentWav(): ByteArray {
            val sampleRate = 8000
            val dataSize = sampleRate * 3 / 10 * 2
            val out = java.io.ByteArrayOutputStream()
            fun int(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff); out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff) }
            fun short(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
            out.write("RIFF".toByteArray()); int(36 + dataSize); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); int(16); short(1); short(1); int(sampleRate); int(sampleRate * 2); short(2); short(16)
            out.write("data".toByteArray()); int(dataSize)
            out.write(ByteArray(dataSize))
            return out.toByteArray()
        }
    }
}
