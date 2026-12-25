package com.voiceos.app.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.voiceos.app.domain.model.VoiceLanguage

class AndroidSpeechInput(
    context: Context,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit,
) : RecognitionListener {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var activeLanguage = VoiceLanguage.ENGLISH
    private var usingOnDeviceRecognizer = false
    private var fallbackAttempted = false

    fun startListening(language: VoiceLanguage) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            onError("Speech recognition is not available on this device.")
            return
        }
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        activeLanguage = language
        fallbackAttempted = false

        val preferOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        startRecognizer(preferOnDevice)
    }

    private fun startRecognizer(onlyOnDevice: Boolean) {
        usingOnDeviceRecognizer = onlyOnDevice
        val speechRecognizer = try {
            if (onlyOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        } catch (_: IllegalStateException) {
            if (onlyOnDevice && !fallbackAttempted) {
                fallbackToSystemRecognizer()
            } else {
                onError("Speech recognition service could not be started.")
            }
            return
        } catch (_: UnsupportedOperationException) {
            if (onlyOnDevice && !fallbackAttempted) {
                fallbackToSystemRecognizer()
            } else {
                onError("Speech recognition service could not be started.")
            }
            return
        }
        recognizer = speechRecognizer
        speechRecognizer.setRecognitionListener(this)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguage.localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLanguage.localeTag)
        }
        try {
            speechRecognizer.startListening(intent)
        } catch (_: IllegalStateException) {
            if (onlyOnDevice && !fallbackAttempted) {
                fallbackToSystemRecognizer()
            } else {
                onError("Speech input could not be started.")
            }
        } catch (_: SecurityException) {
            onError("Microphone permission is unavailable.")
        }
    }

    fun destroy() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun fallbackToSystemRecognizer() {
        fallbackAttempted = true
        recognizer?.destroy()
        recognizer = null
        startRecognizer(onlyOnDevice = false)
    }

    override fun onResults(results: Bundle?) {
        val recognizedText = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
        if (recognizedText.isNullOrBlank()) {
            onError("No speech was recognized.")
        } else {
            onResult(recognizedText)
        }
    }

    override fun onError(error: Int) {
        if (
            usingOnDeviceRecognizer &&
            !fallbackAttempted &&
            (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        ) {
            fallbackToSystemRecognizer()
        } else {
            onError("Speech recognition failed (code $error).")
        }
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
