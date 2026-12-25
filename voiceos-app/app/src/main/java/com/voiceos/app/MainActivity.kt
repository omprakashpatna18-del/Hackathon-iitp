package com.voiceos.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.lifecycle.lifecycleScope
import com.voiceos.app.data.AppPreferences
import com.voiceos.app.data.AppState
import com.voiceos.app.data.OrbState
import com.voiceos.app.data.VoiceController
import com.voiceos.app.data.VoiceOsApiClient
import com.voiceos.app.service.VoiceOsForegroundService
import com.voiceos.app.ui.VoiceOsApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var prefs: AppPreferences
    private lateinit var api: VoiceOsApiClient
    private lateinit var voice: VoiceController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        VoiceOsForegroundService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        api = VoiceOsApiClient(prefs)
        voice = VoiceController(
            context = this,
            onTranscript = { text ->
                AppState.update { it.copy(lastUserText = text, orbState = OrbState.THINKING) }
                lifecycleScope.launch {
                    api.sendCommand(text).onSuccess { res ->
                        AppState.update {
                            it.copy(
                                lastSpokenText = res.spoken_text,
                                awaitingConfirmation = res.awaiting_confirmation,
                                isPaymentConfirmation = res.is_payment,
                                confirmationPrompt = if (res.awaiting_confirmation) res.spoken_text else "",
                                orbState = if (res.awaiting_confirmation) OrbState.CONFIRM_REQUIRED else OrbState.IDLE
                            )
                        }
                        voice.speak(res.spoken_text, prefs.language)
                    }.onFailure {
                        AppState.update {
                            it.copy(
                                lastSpokenText = "Could not reach backend at ${prefs.backendUrl}.",
                                orbState = OrbState.ERROR
                            )
                        }
                    }
                }
            },
            onListeningChanged = { listening ->
                AppState.update { it.copy(orbState = if (listening) OrbState.LISTENING else OrbState.IDLE) }
            },
            onSpeakingChanged = { speaking ->
                AppState.update { it.copy(orbState = if (speaking) OrbState.SPEAKING else OrbState.IDLE) }
            },
            onError = { msg ->
                AppState.update { it.copy(lastSpokenText = msg, orbState = OrbState.ERROR) }
            }
        )

        requestCorePermissions()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                VoiceOsApp(
                    prefs = prefs,
                    api = api,
                    onSpeakRequested = { voice.startListening(prefs.language) },
                    onSpeakText = { voice.speak(it, prefs.language) }
                )
            }
        }
    }

    private fun requestCorePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    override fun onDestroy() {
        voice.release()
        super.onDestroy()
    }
}
