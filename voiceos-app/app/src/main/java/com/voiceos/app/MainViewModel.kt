package com.voiceos.app

import android.app.Application
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import com.voiceos.app.data.AppState
import com.voiceos.app.data.OrbState
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.json.*
import okhttp3.WebSocket

private var lastMsgId = 0L
data class Msg(
    val text: String,
    val mine: Boolean,
    val id: Long = ++lastMsgId,
    val requiresConfirmation: Boolean = false,
    val isPayment: Boolean = false,
    val confirmationBusy: Boolean = false,
    val confirmationResolved: String? = null,
)

/** Lets the floating window share the chat while the app is in the background. */
object Session { var vm: MainViewModel? = null }

enum class Orb { IDLE, LISTENING, THINKING, SPEAKING }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = securePrefs(app)
    var language by mutableStateOf(prefs.getString("lang", "en-IN")!!)
    fun cycleLanguage() {
        language = if (language == "en-IN") "hi-IN" else "en-IN"
        prefs.edit().putString("lang", language).apply()
    }
    var url by mutableStateOf(prefs.getString("url", null) ?: "http://127.0.0.1:8000")
    var token by mutableStateOf(prefs.getString("token", "")!!)
    var dark by mutableStateOf(prefs.getBoolean("dark", true))
        private set
    fun toggleTheme() {
        dark = !dark
        prefs.edit().putBoolean("dark", dark).apply()
    }
    var orb by mutableStateOf(Orb.IDLE)
    val messages = mutableStateListOf<Msg>()
    private fun say(text: String) { messages.add(Msg(text, false)) }
    var health by mutableStateOf<Health?>(null)
    val notifications = mutableStateListOf<String>()
    var vaultLabels by mutableStateOf(labels())

    private var api = Api(url, token)
    var insights by mutableStateOf(listOf<JsonObject>())
    var tasks by mutableStateOf(listOf<JsonObject>())
    var pausedCount by mutableIntStateOf(0)
    var snapshot by mutableStateOf<JsonObject?>(null)
        private set
    private var contextLoaded = false
    var contextLoading by mutableStateOf(false)
        private set
    var contextAttempted by mutableStateOf(false)
        private set
    var contextError by mutableStateOf<String?>(null)
        private set
    var askApproval by mutableStateOf<JsonObject?>(null)
    var prefsStatus by mutableStateOf("")

    private fun fetch(method: String, path: String, body: JsonObject? = null, ok: (JsonObject) -> Unit) {
        runCatching {
            api.call(method, path, body) { r -> main.post { r.onSuccess(ok).onFailure { say("Request failed: ${it.message}") } } }
        }
    }
    fun loadInsights() = fetch("GET", "/insights?limit=30&status_filter=pending", null) { o ->
        insights = (o["insights"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    }
    fun loadTasks() = fetch("GET", "/tasks?limit=10", null) { o ->
        tasks = (o["tasks"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        pausedCount = o["paused_count"]?.jsonPrimitive?.intOrNull ?: 0
    }
    fun clearTasks() = fetch("DELETE", "/tasks", null) {
        tasks = emptyList()
        pausedCount = 0
        AppState.update { it.copy(activePlan = null) }
    }
    fun stopTask() {
        fetch("POST", "/interrupt", null) { o ->
            orb = Orb.IDLE
            say(o.str("spoken_text").ifEmpty { "Stopped." })
            loadTasks()
        }
    }
    fun act(id: String, approve: Boolean) =
        fetch("POST", "/insights/$id/" + if (approve) "approve" else "dismiss") { o ->
            insights = insights.filterNot { it.str("insight_id") == id }
            if (approve) say(o.str("spoken_text").ifEmpty { "Done." })
        }
    fun loadContext(force: Boolean = false) {
        if (contextLoading || (contextLoaded && !force)) return
        contextLoading = true
        contextAttempted = true
        contextError = null
        runCatching {
            api.call("GET", "/context", null) { result -> main.post {
                contextLoading = false
                result.onSuccess {
                    snapshot = it
                    contextLoaded = true
                    contextError = null
                }.onFailure {
                    // Keep the last good snapshot visible during refresh failures.
                    contextError = it.message ?: "Connection unavailable"
                }
            } }
        }.onFailure {
            contextLoading = false
            contextError = it.message ?: "Connection unavailable"
        }
    }
    fun savePreferences(values: Map<String, String>) {
        prefsStatus = "Saving…"
        val body = buildJsonObject { put("preferences", buildJsonObject { values.forEach { put(it.key, it.value) } }) }
        fetch("PUT", "/preferences", body) { prefsStatus = "Saved on your PC." }
    }
    private var socket: WebSocket? = null
    private var recognizer: SpeechRecognizer? = null
    private var confirmationRequestInFlight = false

    private val poll = object : Runnable {
        override fun run() {
            api.health { r -> main.post { health = r.getOrNull() } }
            if (socket == null) listenEvents()
            main.postDelayed(this, 15000)
        }
    }

    init {
        main.post(poll)
        Session.vm = this
    }

    private fun listenEvents() {
        lateinit var ws: WebSocket
        ws = api.events({ type, data -> main.post {
            if (type == "proactive_insight") {
                insights = listOf(data) + insights.filterNot { it.str("insight_id") == data.str("insight_id") }
            }
            if (type == "auto_action_executed") say("Done: " + data.str("summary"))
            val text = (data["brief"] ?: data["spoken_text"])?.jsonPrimitive?.content.orEmpty()
            if (type == "notification") notifications.add(0, text)
            if (type == "device_status") api.health { r -> main.post { health = r.getOrNull() } }
        } }, { main.post { if (socket === ws) socket = null } })
        socket = ws
    }

    fun saveConnection() {
        prefs.edit().putString("url", url).putString("token", token).apply()
        socket?.cancel()
        socket = null
        if (ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            com.voiceos.app.service.VoiceOsForegroundService.start(getApplication())
        } else {
            say("Connection saved. Allow microphone access in Phone control to start the voice bridge.")
        }
        runCatching { api = Api(url, token) }.onFailure { say("Invalid server URL.") }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        messages.add(Msg(t, true))
        request("/command", t)
    }
    private fun request(path: String, utterance: String?) {
        orb = Orb.THINKING
        runCatching {
            api.post(path, utterance) { result -> main.post {
                result.onSuccess {
                    if (it.awaiting_confirmation) showConfirmation(it.spoken_text, it.is_payment)
                    else say(it.spoken_text)
                    // The foreground service is the single owner of spoken replies.
                    orb = Orb.IDLE
                    loadTasks()
                }.onFailure {
                    orb = Orb.IDLE
                    say("Could not reach the agent: ${it.message}")
                }
            } }
        }.onFailure { orb = Orb.IDLE; say("Bad request: ${it.message}") }
    }


    /** Add one inline chat confirmation. Repeated HTTP/WS delivery updates the same pending card. */
    fun showConfirmation(prompt: String, isPayment: Boolean = false) {
        val text = prompt.ifBlank { "Do you want me to continue?" }
        val existing = messages.indexOfLast { !it.mine && it.requiresConfirmation && it.confirmationResolved == null }
        if (existing >= 0) {
            val current = messages[existing]
            if (current.text == text) return
            messages[existing] = current.copy(confirmationResolved = "Replaced")
        }
        messages.add(Msg(text, mine = false, requiresConfirmation = true, isPayment = isPayment))
        orb = Orb.IDLE
    }

    fun confirmPending(messageId: Long, approve: Boolean) {
        if (confirmationRequestInFlight) return
        val index = messages.indexOfFirst { it.id == messageId && it.requiresConfirmation && it.confirmationResolved == null }
        if (index < 0) return
        confirmationRequestInFlight = true
        messages[index] = messages[index].copy(confirmationBusy = true)
        val path = if (approve) "/confirm" else "/cancel"
        runCatching {
            api.post(path, null) { result -> main.post {
                confirmationRequestInFlight = false
                val currentIndex = messages.indexOfFirst { it.id == messageId }
                if (currentIndex >= 0) {
                    messages[currentIndex] = messages[currentIndex].copy(
                        confirmationBusy = false,
                        confirmationResolved = if (result.isSuccess) if (approve) "Confirmed" else "Cancelled" else null
                    )
                }
                result.onSuccess { reply ->
                    AppState.update { it.copy(awaitingConfirmation = false, orbState = com.voiceos.app.data.OrbState.IDLE) }
                    if (reply.spoken_text.isNotBlank()) say(reply.spoken_text)
                }.onFailure { error ->
                    say("Could not ${if (approve) "confirm" else "cancel"}: ${error.message}")
                }
            } }
        }.onFailure { error ->
            confirmationRequestInFlight = false
            val currentIndex = messages.indexOfFirst { it.id == messageId }
            if (currentIndex >= 0) messages[currentIndex] = messages[currentIndex].copy(confirmationBusy = false)
            say("Could not ${if (approve) "confirm" else "cancel"}: ${error.message}")
        }
    }

    /** Call only after RECORD_AUDIO is granted. */
    fun listen() {
        if (orb == Orb.THINKING || orb == Orb.LISTENING) return
        if (!SpeechRecognizer.isRecognitionAvailable(getApplication())) {
            say("Speech recognition is not available. Type instead.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(getApplication()).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    orb = Orb.IDLE
                    results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.let(::send)
                }
                override fun onError(error: Int) {
                    orb = Orb.IDLE
                    val reason = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "mic audio error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "mic permission missing"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network issue"
                        SpeechRecognizer.ERROR_NO_MATCH -> "no speech detected"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "mic busy, wait a second"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "timed out listening"
                        else -> "error $error"
                    }
                    say("Mic: $reason. Tap again to speak.")
                }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language))
        }
        orb = Orb.LISTENING
    }

    private fun labels() = prefs.all.keys.filter { it.startsWith("cred:") }.map { it.removePrefix("cred:") }.sorted()
    fun saveSecret(label: String, secret: String) {
        prefs.edit().putString("cred:$label", secret).apply()
        vaultLabels = labels()
    }
    fun deleteSecret(label: String) {
        prefs.edit().remove("cred:$label").apply()
        vaultLabels = labels()
    }

    override fun onCleared() {
        Session.vm = null
        main.removeCallbacksAndMessages(null)
        socket?.cancel()
        recognizer?.destroy()
    }
}
