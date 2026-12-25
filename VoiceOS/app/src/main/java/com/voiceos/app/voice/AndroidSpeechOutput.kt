package com.voiceos.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.voiceos.app.domain.model.VoiceLanguage
import java.util.Locale

class AndroidSpeechOutput(
    context: Context,
    private val onStarted: () -> Unit,
    private val onFinished: () -> Unit,
    private val onLanguageFallback: (String) -> Unit,
    private val onError: (String) -> Unit,
) : TextToSpeech.OnInitListener {
    private val textToSpeech = TextToSpeech(context.applicationContext, this)
    private var isReady = false
    private var queuedSpeech: Pair<String, VoiceLanguage>? = null
    private var activeUtteranceId: String? = null
    private var nextUtteranceId = 0

    fun speak(text: String, language: VoiceLanguage) {
        if (text.isBlank()) {
            queuedSpeech = null
            textToSpeech.stop()
            activeUtteranceId = null
            onFinished()
            return
        }
        if (!isReady) {
            queuedSpeech = text to language
            return
        }
        textToSpeech.stop()
        activeUtteranceId = null
        speakReadyText(text, language)
    }

    fun destroy() {
        stop()
        textToSpeech.shutdown()
    }

    fun stop() {
        queuedSpeech = null
        textToSpeech.stop()
        activeUtteranceId = null
        onFinished()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            queuedSpeech = null
            onError("Text-to-speech could not be initialized.")
            onFinished()
            return
        }
        isReady = true
        textToSpeech.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == activeUtteranceId) onStarted()
                }

                override fun onDone(utteranceId: String?) {
                    finishUtterance(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    finishUtterance(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == activeUtteranceId) {
                        onError("Text-to-speech playback failed.")
                    }
                    finishUtterance(utteranceId)
                }
            },
        )
        queuedSpeech?.let { (text, language) -> speakReadyText(text, language) }
        queuedSpeech = null
    }

    private fun speakReadyText(text: String, language: VoiceLanguage) {
        val requestedLocale = language.locale
        val requestedAvailability = textToSpeech.setLanguage(requestedLocale)
        if (requestedAvailability < TextToSpeech.LANG_AVAILABLE) {
            val fallbackLocale = if (language == VoiceLanguage.HINDI) {
                Locale.ENGLISH
            } else {
                Locale.getDefault()
            }
            val fallbackAvailability = textToSpeech.setLanguage(fallbackLocale)
            if (fallbackAvailability < TextToSpeech.LANG_AVAILABLE) {
                activeUtteranceId = null
                onError("No compatible text-to-speech voice is installed.")
                onFinished()
                return
            }
            onLanguageFallback("The ${language.label} voice is unavailable; using ${fallbackLocale.displayLanguage}.")
        }

        val utteranceId = "voiceos-response-${nextUtteranceId++}"
        activeUtteranceId = utteranceId
        val result = textToSpeech.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId,
        )
        if (result == TextToSpeech.ERROR) {
            onError("Text-to-speech playback failed.")
            finishUtterance(utteranceId)
        }
    }

    private fun finishUtterance(utteranceId: String?) {
        if (utteranceId == activeUtteranceId) {
            activeUtteranceId = null
            onFinished()
        }
    }
}
