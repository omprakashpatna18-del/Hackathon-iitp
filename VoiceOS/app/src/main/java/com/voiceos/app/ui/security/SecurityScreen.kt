package com.voiceos.app.ui.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.voiceos.app.domain.model.VaultCredential
import com.voiceos.app.ui.EventStreamState
import com.voiceos.app.ui.VoiceOsUiState
import com.voiceos.app.ui.components.SectionHeading
import com.voiceos.app.ui.components.SecurityStatusRow
import com.voiceos.app.ui.components.StatusPill
import com.voiceos.app.ui.components.VoiceCard
import com.voiceos.app.ui.theme.VoiceAccent
import com.voiceos.app.ui.theme.VoiceBackground
import com.voiceos.app.ui.theme.VoiceCyan
import com.voiceos.app.ui.theme.VoiceDanger
import com.voiceos.app.ui.theme.VoiceMuted
import com.voiceos.app.ui.theme.VoiceWarning

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SecurityScreen(
    state: VoiceOsUiState,
    vaultState: CredentialVaultUiState,
    vaultViewModel: CredentialVaultViewModel,
    onReconnectNotifications: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var microphoneGranted by remember(context) { mutableStateOf(hasMicrophonePermission(context)) }
    var label by rememberSaveable { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<VaultCredential?>(null) }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        microphoneGranted = granted
    }

    DisposableEffect(lifecycleOwner, context, vaultViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                microphoneGranted = hasMicrophonePermission(context)
            } else if (event == Lifecycle.Event.ON_STOP) {
                vaultViewModel.hideRevealedSecrets()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vaultViewModel.hideRevealedSecrets()
        }
    }
    LaunchedEffect(vaultViewModel) {
        vaultViewModel.refresh()
    }
    LaunchedEffect(vaultState.saveCompletedCount) {
        if (vaultState.saveCompletedCount > 0) {
            label = ""
            secret = ""
        }
    }

    Scaffold(
        containerColor = VoiceBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Security & Vault", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Privacy controls for your assistant",
                            color = VoiceMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = VoiceBackground),
            )
        },
    ) { contentPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(
                        horizontal = 18.dp,
                        vertical = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                item {
                    VoiceCard {
                        Column(
                            modifier = Modifier.padding(horizontal = 17.dp, vertical = 6.dp),
                        ) {
                            SecurityStatusRow(
                                title = "PII redaction",
                                status = "Backend-managed",
                                detail = "The current API does not expose a live redaction status or toggle.",
                                color = VoiceWarning,
                            )
                            SecurityStatusRow(
                                title = "Screen masking",
                                status = "On",
                                detail = "Android FLAG_SECURE blocks screenshots and recent-app previews.",
                                color = VoiceCyan,
                            )
                            SecurityStatusRow(
                                title = "Payment gatekeeper",
                                status = "Manual",
                                detail = "This app only calls confirm after you tap Confirm.",
                                color = VoiceCyan,
                            )
                        }
                    }
                }

                item {
                    SectionHeading(
                        title = "Permissions",
                        subtitle = "Device access used by Voice OS",
                    )
                }
                item {
                    VoiceCard {
                        Column(
                            modifier = Modifier.padding(horizontal = 17.dp, vertical = 6.dp),
                        ) {
                            SecurityStatusRow(
                                title = "Internet",
                                status = if (hasInternetPermission(context)) "Granted" else "Unavailable",
                                detail = "Required for the Mobilerun Agent API and notification stream.",
                                color = if (hasInternetPermission(context)) VoiceCyan else VoiceDanger,
                            )
                            SecurityStatusRow(
                                title = "Microphone",
                                status = if (microphoneGranted) "Granted" else "Not granted",
                                detail = if (microphoneGranted) {
                                    "Voice input can use the device speech recognizer."
                                } else {
                                    "Grant access when you want to speak commands."
                                },
                                color = if (microphoneGranted) VoiceCyan else VoiceWarning,
                            )
                            if (!microphoneGranted) {
                                Button(
                                    onClick = {
                                        microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                ) {
                                    Text("Grant microphone access")
                                }
                            }
                            SecurityStatusRow(
                                title = "Backend notifications",
                                status = if (state.eventStreamState == EventStreamState.CONNECTED) {
                                    "Connected"
                                } else {
                                    "Disconnected"
                                },
                                detail = "Notifications arrive from the backend event stream; no local listener is used.",
                                color = if (state.eventStreamState == EventStreamState.CONNECTED) {
                                    VoiceCyan
                                } else {
                                    VoiceWarning
                                },
                            )
                            if (state.eventStreamState != EventStreamState.CONNECTED) {
                                TextButton(onClick = onReconnectNotifications) {
                                    Text("Reconnect notification stream")
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeading(
                        title = "Local credential vault",
                        subtitle = "Secrets are encrypted with an Android Keystore key and never sent to the backend.",
                    )
                }
                item {
                    VoiceCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(17.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                StatusPill(
                                    label = when (vaultState.secureStorageAvailable) {
                                        true -> "Keystore ready"
                                        false -> "Secure storage unavailable"
                                        null -> "Checking secure storage"
                                    },
                                    color = when (vaultState.secureStorageAvailable) {
                                        true -> VoiceCyan
                                        false -> VoiceDanger
                                        null -> VoiceAccent
                                    },
                                )
                                if (vaultState.isLoading) {
                                    CircularProgressIndicator()
                                }
                            }
                            Text(
                                "Only labels are listed. Saved secret values stay masked unless you explicitly reveal one.",
                                color = VoiceMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = label,
                                onValueChange = { label = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Credential label") },
                                placeholder = { Text("For example, work account") },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = secret,
                                onValueChange = { secret = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Secret") },
                                placeholder = { Text("Stored encrypted on this device") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                            )
                            Button(
                                onClick = { vaultViewModel.saveCredential(label, secret) },
                                enabled = label.isNotBlank() &&
                                    secret.isNotEmpty() &&
                                    !vaultState.isSaving &&
                                    vaultState.secureStorageAvailable != false,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null)
                                Text(
                                    if (vaultState.isSaving) " Saving securely..." else " Save credential",
                                    modifier = Modifier.padding(start = 7.dp),
                                )
                            }
                            vaultState.message?.let {
                                Text(it, color = VoiceCyan, style = MaterialTheme.typography.bodySmall)
                            }
                            vaultState.error?.let {
                                Text(it, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                if (vaultState.credentials.isNotEmpty()) {
                    item { SectionHeading("Saved labels") }
                    items(vaultState.credentials, key = { it.id }) { credential ->
                        CredentialCard(
                            credential = credential,
                            secret = vaultState.revealedSecrets[credential.id],
                            isRevealing = vaultState.revealingId == credential.id,
                            onToggleVisibility = {
                                vaultViewModel.toggleSecretVisibility(credential.id)
                            },
                            onDelete = { deleteTarget = credential },
                        )
                    }
                }
                }
            }
        }
    }

    deleteTarget?.let { credential ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove credential?") },
            text = { Text("The encrypted secret for “${credential.label}” will be deleted from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vaultViewModel.deleteCredential(credential.id)
                        deleteTarget = null
                    },
                ) {
                    Text("Remove", color = VoiceDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Keep it") }
            },
        )
    }
}

@Composable
private fun CredentialCard(
    credential: VaultCredential,
    secret: String?,
    isRevealing: Boolean,
    onToggleVisibility: () -> Unit,
    onDelete: () -> Unit,
) {
    VoiceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(credential.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        secret ?: "••••••••••••",
                        color = if (secret == null) VoiceMuted else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                IconButton(onClick = onToggleVisibility, enabled = !isRevealing) {
                    if (isRevealing) {
                        CircularProgressIndicator()
                    } else {
                        Icon(
                            imageVector = if (secret == null) {
                                Icons.Filled.Visibility
                            } else {
                                Icons.Filled.VisibilityOff
                            },
                            contentDescription = if (secret == null) "Reveal secret" else "Hide secret",
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete credential",
                        tint = VoiceDanger,
                    )
                }
            }
        }
    }
}

private fun hasMicrophonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

private fun hasInternetPermission(context: Context): Boolean =
    context.packageManager.checkPermission(
        Manifest.permission.INTERNET,
        context.packageName,
    ) == PackageManager.PERMISSION_GRANTED
