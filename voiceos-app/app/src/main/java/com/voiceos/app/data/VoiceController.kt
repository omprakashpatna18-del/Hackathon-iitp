package com.voiceos.app.data

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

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
    private val ttsExecutor = Executors.newSingleThreadExecutor()
    private var mediaPlayer: MediaPlayer? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        if (enableSpeech) tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale("en", "IN")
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
                else -> Locale("en", "IN")
            }
            tts?.language = locale
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    /** Play natural Gemini neural voice from backend GET /tts; falls back to local TTS on error. */
    fun speakNatural(text: String, backendUrl: String, authToken: String = "", languageName: String = "Hinglish") {
        if (!enableSpeech || text.isBlank()) return
        if (backendUrl.isBlank()) {
            speak(text, languageName)
            return
        }
        ttsExecutor.execute {
            var played = false
            try {
                val encoded = URLEncoder.encode(text.take(400), "UTF-8")
                val tokenParam = if (authToken.isNotBlank()) "&token=${URLEncoder.encode(authToken, "UTF-8")}" else ""
                val url = URL("${backendUrl.trimEnd('/')}/tts?text=$encoded$tokenParam")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 15000
                    if (authToken.isNotBlank()) setRequestProperty("Authorization", "Bearer $authToken")
                }
                if (conn.responseCode == 200) {
                    val tmp = File(context.cacheDir, "gemini_tts.wav")
                    conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    conn.disconnect()
                    mainHandler.post {
                        runCatching {
                            stopSpeaking()
                            mediaPlayer = MediaPlayer().apply {
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                        .build()
                                )
                                setDataSource(tmp.absolutePath)
                                setOnPreparedListener {
                                    onSpeakingChanged(true)
                                    it.start()
                                }
                                setOnCompletionListener {
                                    onSpeakingChanged(false)
                                    it.release()
                                    if (mediaPlayer === it) mediaPlayer = null
                                }
                                setOnErrorListener { mp, _, _ ->
                                    onSpeakingChanged(false)
                                    mp.release()
                                    if (mediaPlayer === mp) mediaPlayer = null
                                    true
                                }
                                prepareAsync()
                            }
                        }.onFailure { speak(text, languageName) }
                    }
                    played = true
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                played = false
            }
            if (!played) speak(text, languageName)
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { tts?.stop() }
            onSpeakingChanged(false)
        }
    }

    fun release() {
        mainHandler.post {
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { recognizer?.destroy() }
            runCatching { tts?.shutdown() }
            recognizer = null
            tts = null
        }
        ttsExecutor.shutdownNow()
    }
}
