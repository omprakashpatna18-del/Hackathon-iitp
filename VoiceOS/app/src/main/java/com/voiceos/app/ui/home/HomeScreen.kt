package com.voiceos.app.ui.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.voiceos.app.ui.VoiceOsUiState
import com.voiceos.app.voice.AndroidSpeechInput

@Composable
fun HomeScreen(
    state: VoiceOsUiState,
    onRefresh: () -> Unit,
    onSendCommand: (String) -> Unit,
    onError: (String) -> Unit,
    onOpenConfirmation: () -> Unit,
) {
    var command by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val latestOnRecognized by rememberUpdatedState<(String) -> Unit>({ command = it })
    val latestOnError by rememberUpdatedState(onError)
    val speechInput = remember(context) {
        AndroidSpeechInput(
            context = context,
            onResult = { recognized -> latestOnRecognized(recognized) },
            onError = { message -> latestOnError(message) },
        )
    }
    DisposableEffect(speechInput) {
        onDispose { speechInput.destroy() }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            speechInput.startListening()
        } else {
            onError("Microphone permission was not granted.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Voice OS", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Send commands to your Mobilerun Agent backend.",
            style = MaterialTheme.typography.bodyLarge,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Backend status", style = MaterialTheme.typography.titleMedium)
                Text(
                    state.health?.let { health ->
                        "API: ${health.status} · Device: ${health.device} · " +
                            "ADB: ${if (health.adbConnected) "connected" else "disconnected"} · " +
                            "Apps cached: ${health.appsCached}"
                    } ?: "Waiting for a response from the backend.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh, enabled = !state.isRefreshing) {
                        Text("Refresh")
                    }
                    if (state.isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.height(36.dp))
                    }
                }
            }
        }

        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Command") },
            placeholder = { Text("Type a command for the agent") },
            minLines = 2,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onSendCommand(command)
                    command = ""
                },
                enabled = command.isNotBlank() && !state.isSubmitting,
            ) {
                Text(if (state.isSubmitting) "Sending..." else "Send command")
            }
            OutlinedButton(
                onClick = {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        speechInput.startListening()
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !state.isSubmitting,
            ) {
                Text("Speak")
            }
        }

        state.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error)
        }

        state.reply?.let { reply ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Agent response", style = MaterialTheme.typography.titleMedium)
                    Text(reply.spokenText.ifBlank { "The backend returned no spoken response." })
                    if (reply.isPayment) {
                        Text(
                            "The backend marked this action as payment-related.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (reply.awaitingConfirmation) {
                        Button(onClick = onOpenConfirmation) {
                            Text("Review confirmation")
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
