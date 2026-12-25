package com.voiceos.app.data

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

class VoiceController(
    private val context: Context,
    private val onTranscript: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val enableRecognition: Boolean = true,
    private val enableSpeech: Boolean = true
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        if (enableSpeech) tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                selectBestIndianVoice(Locale("en", "IN"))
                tts?.setSpeechRate(0.94f)
                tts?.setPitch(1.0f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post { onSpeakingChanged(true) }
                    }
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { onSpeakingChanged(false) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { onSpeakingChanged(false) }
                    }
                })
            }
        }
    }

    private fun selectBestIndianVoice(targetLocale: Locale) {
        val engine = tts ?: return
        val langPrefix = targetLocale.language.lowercase()
        val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val indianMatches = voices.filter { v ->
            val loc = v.locale ?: return@filter false
            loc.language.equals(langPrefix, ignoreCase = true) &&
                loc.country.equals("IN", ignoreCase = true)
        }
        val preferred = indianMatches.maxByOrNull { v ->
            var score = v.quality
            val name = v.name.lowercase()
            if (!v.isNetworkConnectionRequired) score += 200
            if (name.contains("neural") || name.contains("wavenet")) score += 300
            if (name.contains("-in-x-")) score += 100
            if (name.contains("female") || name.contains("end") || name.contains("ena") || name.contains("hin")) score += 20
            score
        }
        if (preferred != null) {
            runCatching { engine.voice = preferred }
        } else {
            engine.language = targetLocale
        }
    }

    fun startListening(languageName: String = "Hinglish") {
        if (!enableRecognition) return
        mainHandler.post {
            stopSpeaking()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Speech recognition unavailable on this device.")
                return@post
            }
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() = onListeningChanged(false)
                    override fun onError(error: Int) {
                        onListeningChanged(false)
                        if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_CLIENT) {
                            onError("Mic error ($error). Please try again.")
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        onListeningChanged(false)
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                        if (!text.isNullOrEmpty()) onTranscript(text)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val localeTag = when (languageName.lowercase()) {
                "hindi" -> "hi-IN"
                "marathi" -> "mr-IN"
                "tamil" -> "ta-IN"
                "telugu" -> "te-IN"
                "bengali" -> "bn-IN"
                else -> "en-IN"
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer?.startListening(intent)
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            onListeningChanged(false)
        }
    }

    fun speak(text: String, languageName: String = "Hinglish") {
        if (!enableSpeech || !ttsReady || text.isBlank()) return
        mainHandler.post {
            val locale = when (languageName.lowercase()) {
                "hindi" -> Locale("hi", "IN")
                "marathi" -> Locale("mr", "IN")
                "tamil" -> Locale("ta", "IN")
                "telugu" -> Locale("te", "IN")
                "bengali" -> Locale("bn", "IN")
                else -> Locale("en", "IN")
            }
            selectBestIndianVoice(locale)
            tts?.setSpeechRate(0.94f)
            tts?.setPitch(1.0f)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            runCatching { tts?.stop() }
            onSpeakingChanged(false)
        }
    }

    fun release() {
        mainHandler.post {
            runCatching { recognizer?.destroy() }
            runCatching { tts?.shutdown() }
            recognizer = null
            tts = null
        }
    }
}
