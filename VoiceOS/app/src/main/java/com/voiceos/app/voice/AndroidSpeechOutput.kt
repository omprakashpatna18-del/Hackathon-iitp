package com.voiceos.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class AndroidSpeechOutput(
    context: Context,
    private val onStarted: () -> Unit,
    private val onFinished: () -> Unit,
) : TextToSpeech.OnInitListener {
    private val textToSpeech = TextToSpeech(context.applicationContext, this)
    private var isReady = false
    private var queuedText: String? = null
    private var activeUtteranceId: String? = null
    private var nextUtteranceId = 0

    fun speak(text: String) {
        if (text.isBlank()) {
            onFinished()
            return
        }
        if (!isReady) {
            queuedText = text
            return
        }
        speakReadyText(text)
    }

    fun destroy() {
        textToSpeech.stop()
        textToSpeech.shutdown()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            onFinished()
            return
        }
        isReady = true
        textToSpeech.language = Locale.getDefault()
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
                    finishUtterance(utteranceId)
                }
            },
        )
        queuedText?.let(::speakReadyText)
        queuedText = null
    }

    private fun speakReadyText(text: String) {
        val utteranceId = "voiceos-response-${nextUtteranceId++}"
        activeUtteranceId = utteranceId
        val result = textToSpeech.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId,
        )
        if (result == TextToSpeech.ERROR) finishUtterance(utteranceId)
    }

    private fun finishUtterance(utteranceId: String?) {
        if (utteranceId == activeUtteranceId) {
            activeUtteranceId = null
            onFinished()
        }
    }
}
