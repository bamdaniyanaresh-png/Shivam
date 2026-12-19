package com.shivam.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shivam.ai.data.Settings
import java.util.Locale

/**
 * Push-to-talk speech input and spoken replies using Android's SpeechRecognizer / TextToSpeech.
 * The microphone is only opened after an explicit tap and is released when recognition ends or is cancelled.
 * Whether recognition is on-device or cloud-based is decided by the device's speech service, not by Shivam.
 */
class VoiceController(private val app: Context, private val settings: Settings) {
    var listening by mutableStateOf(false); private set
    var speaking by mutableStateOf(false); private set
    var partial by mutableStateOf(""); private set
    var status by mutableStateOf("Idle"); private set

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: ((TextToSpeech) -> Unit)? = null

    fun sttAvailable() = SpeechRecognizer.isRecognitionAvailable(app)

    fun offlineStatus(): String =
        if (Build.VERSION.SDK_INT >= 33) {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) "On-device recognition: available"
            else "On-device recognition: not available (the speech service may use the internet)"
        } else "On-device recognition: unknown on this Android version (the speech service may use the internet)"

    fun start(onFinal: (String) -> Unit) = main.post { startMain(onFinal) }
    fun stop() { main.post { recognizer?.stopListening() } }
    fun cancel() { main.post { releaseRecognizer(); status = "Cancelled" } }

    private fun startMain(onFinal: (String) -> Unit) {
        if (listening) return
        if (!sttAvailable()) { status = "Speech recognition is not available on this device"; return }
        stopSpeaking()
        val r = SpeechRecognizer.createSpeechRecognizer(app)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status = "Listening..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { status = "Processing..." }
            override fun onError(error: Int) { releaseRecognizer(); status = errorText(error) }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                releaseRecognizer()
                if (t.isBlank()) status = "Nothing recognised" else { status = "Heard you"; onFinal(t) }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.voiceLang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, settings.preferOfflineSpeech)
        partial = ""; listening = true; status = "Starting microphone..."
        r.startListening(i)
    }

    private fun releaseRecognizer() {
        listening = false; partial = ""
        recognizer?.destroy(); recognizer = null
    }

    private fun errorText(e: Int) = when (e) {
        SpeechRecognizer.ERROR_NO_MATCH -> "Nothing recognised"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech service needs internet (or is offline)"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech service busy, try again"
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        else -> "Speech recognition error ($e)"
    }

    fun speak(text: String) {
        val clean = text.replace(Regex("(?s)```.*?```"), " code omitted. ").replace(Regex("[*_#`>]"), "").replace(Regex("\\s+"), " ").trim().take(3000)
        if (clean.isBlank()) return
        main.post {
            ensureTts { t ->
                val res = t.setLanguage(Locale.forLanguageTag(settings.voiceLang))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) status = "Voice for ${settings.voiceLang} is not installed"
                t.setSpeechRate(settings.speechRate)
                t.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "shivam")
            }
        }
    }

    private fun ensureTts(block: (TextToSpeech) -> Unit) {
        val t = tts
        if (t != null && ttsReady) { block(t); return }
        pending = block
        if (t == null) {
            tts = TextToSpeech(app) { st ->
                ttsReady = st == TextToSpeech.SUCCESS
                val engine = tts
                if (ttsReady && engine != null) {
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) { speaking = true }
                        override fun onDone(utteranceId: String?) { speaking = false }
                        @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { speaking = false }
                    })
                    pending?.invoke(engine); pending = null
                } else status = "Text-to-speech is unavailable on this device"
            }
        }
    }

    fun stopSpeaking() { main.post { tts?.stop(); speaking = false } }

    fun shutdown() { main.post { releaseRecognizer(); tts?.stop(); tts?.shutdown(); tts = null; ttsReady = false } }
}
