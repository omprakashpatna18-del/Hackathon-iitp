package com.voiceos.app.ui.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.voiceos.app.ui.EventStreamState
import com.voiceos.app.ui.VoiceInteractionState
import com.voiceos.app.ui.VoiceOsUiState
import com.voiceos.app.domain.model.VoiceLanguage
import com.voiceos.app.ui.components.SectionHeading
import com.voiceos.app.ui.components.StatusPill
import com.voiceos.app.ui.components.VoiceCard
import com.voiceos.app.ui.components.VoiceOrb
import com.voiceos.app.ui.theme.VoiceAccent
import com.voiceos.app.ui.theme.VoiceBackground
import com.voiceos.app.ui.theme.VoiceCyan
import com.voiceos.app.ui.theme.VoiceDanger
import com.voiceos.app.ui.theme.VoiceMuted
import com.voiceos.app.ui.theme.VoiceSurfaceRaised
import com.voiceos.app.ui.theme.VoiceText
import com.voiceos.app.voice.AndroidSpeechInput

private val quickCommands = listOf(
    "Battery check karo.",
    "Office group mute karo.",
    "Mummy ko message bhejo.",
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun HomeScreen(
    state: VoiceOsUiState,
    onDraftChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSendCommand: (String) -> Unit,
    onSendRecognizedCommand: (String) -> Unit,
    onVoiceStateChanged: (VoiceInteractionState) -> Unit,
    onVoiceError: (String) -> Unit,
    onLanguageChange: (VoiceLanguage) -> Unit,
    onOpenConfirmation: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnRecognized by rememberUpdatedState(onSendRecognizedCommand)
    val currentOnVoiceError by rememberUpdatedState(onVoiceError)
    val speechInput = remember(context) {
        AndroidSpeechInput(
            context = context,
            onResult = currentOnRecognized,
            onError = currentOnVoiceError,
        )
    }
    DisposableEffect(speechInput, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                speechInput.destroy()
                onVoiceStateChanged(VoiceInteractionState.IDLE)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            speechInput.destroy()
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onVoiceStateChanged(VoiceInteractionState.LISTENING)
            speechInput.startListening(state.speechLanguage)
        } else {
            onVoiceError("Microphone permission was not granted.")
        }
    }
    val startListening = {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            onVoiceStateChanged(VoiceInteractionState.LISTENING)
            speechInput.startListening(state.speechLanguage)
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(state.voiceLaunchRequestId) {
        if (state.voiceLaunchRequestId > 0) startListening()
    }

    Scaffold(
        containerColor = VoiceBackground,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Voice OS", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "YOUR PERSONAL AI ASSISTANT",
                            color = VoiceMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.isRefreshing) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(19.dp))
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh backend")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = VoiceBackground,
                ),
            )
        },
        bottomBar = {
            CommandComposer(
                value = state.draftCommand,
                isSending = state.isSubmitting,
                onValueChange = onDraftChange,
                onSend = { onSendCommand(state.draftCommand) },
                onListen = startListening,
            )
        },
    ) { scaffoldPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding),
        ) {
            val horizontalPadding = if (maxWidth > 700.dp) 28.dp else 18.dp
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = horizontalPadding,
                        vertical = 14.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item {
                        ConnectionCard(
                            state = state,
                            onOpenConfirmation = onOpenConfirmation,
                        )
                    }
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VoiceOrb(
                                voiceState = state.voiceState,
                                onClick = startListening,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VoiceLanguage.values().forEach { language ->
                                    FilterChip(
                                        selected = state.speechLanguage == language,
                                        onClick = { onLanguageChange(language) },
                                        label = { Text(language.label) },
                                    )
                                }
                            }
                            Text(
                                text = when (state.voiceState) {
                                    VoiceInteractionState.IDLE -> "Tap the orb and say hello"
                                    VoiceInteractionState.LISTENING -> "Listening..."
                                    VoiceInteractionState.THINKING -> "Your agent is thinking"
                                    VoiceInteractionState.SPEAKING -> "Speaking"
                                },
                                color = VoiceMuted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    item {
                        SectionHeading(
                            title = "Quick commands",
                            subtitle = "One tap sends a real command to your agent",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(end = 4.dp),
                        ) {
                            items(quickCommands) { command ->
                                AssistChip(
                                    onClick = { onSendCommand(command) },
                                    label = { Text(command) },
                                    enabled = !state.isSubmitting,
                                )
                            }
                        }
                    }
                    item {
                        ResponseCard(
                            state = state,
                            onOpenConfirmation = onOpenConfirmation,
                        )
                    }
                    item {
                        AnimatedVisibility(visible = state.error != null) {
                            Text(
                                text = state.error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: VoiceOsUiState,
    onOpenConfirmation: () -> Unit,
) {
    val backendReady = state.health?.status == "ok"
    VoiceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "MOBILERUN AGENT",
                        color = VoiceMuted,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        state.health?.device ?: "Waiting for backend",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                StatusPill(
                    label = if (backendReady) "Connected" else "Offline",
                    color = if (backendReady) VoiceCyan else VoiceDanger,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    label = if (state.health?.adbConnected == true) "Device online" else "Device offline",
                    color = if (state.health?.adbConnected == true) VoiceCyan else VoiceMuted,
                )
                state.health?.let {
                    StatusPill(
                        label = "${it.appsCached} apps",
                        color = VoiceAccent,
                    )
                }
            }
            AnimatedVisibility(visible = state.pendingConfirmation) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenConfirmation),
                    color = VoiceSurfaceRaised,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Action needs your confirmation", color = VoiceText)
                        Text("Review  ›", color = VoiceCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponseCard(
    state: VoiceOsUiState,
    onOpenConfirmation: () -> Unit,
) {
    VoiceCard(modifier = Modifier.animateContentSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeading("Agent response")
            Text(
                text = state.reply?.spokenText
                    ?: "Your agent's response will appear here.",
                color = if (state.reply == null) VoiceMuted else VoiceText,
                style = MaterialTheme.typography.bodyLarge,
            )
            state.lastBackendUtterance?.let { utterance ->
                Text(
                    text = "Heard: $utterance",
                    color = VoiceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.reply?.isPayment == true) {
                StatusPill("Payment action · review carefully", VoiceDanger)
            }
            if (state.pendingConfirmation) {
                Text(
                    text = "A confirmation is waiting. Nothing will run until you choose an action.",
                    color = VoiceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                AssistChip(
                    onClick = onOpenConfirmation,
                    label = { Text("Review action") },
                )
            }
        }
    }
}

@Composable
private fun CommandComposer(
    value: String,
    isSending: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onListen: () -> Unit,
) {
    Surface(color = VoiceBackground, shadowElevation = 12.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask Voice OS anything...") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                enabled = !isSending,
            )
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape),
                color = VoiceSurfaceRaised,
                shape = CircleShape,
            ) {
                IconButton(onClick = onListen, enabled = !isSending) {
                    Icon(Icons.Filled.Mic, contentDescription = "Start voice input")
                }
            }
            FilledIconButton(
                onClick = onSend,
                enabled = value.isNotBlank() && !isSending,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command")
            }
        }
    }
}
