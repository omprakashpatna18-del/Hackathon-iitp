package com.voiceos.app.ui.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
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
    onSaveApiToken: (String) -> Unit,
    onClearApiToken: () -> Unit,
    onReconnectNotifications: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var microphoneGranted by remember(context) { mutableStateOf(hasMicrophonePermission(context)) }
    var label by rememberSaveable { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<VaultCredential?>(null) }
    var editTarget by remember { mutableStateOf<VaultCredential?>(null) }
    var editLabel by remember { mutableStateOf("") }
    var editSecret by remember { mutableStateOf("") }
    var tokenDraft by remember { mutableStateOf("") }
    var showClearTokenConfirmation by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var authenticatedUntilMillis by remember { mutableLongStateOf(0L) }
    var pendingAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val activity = context as? FragmentActivity
    val allowedAuthenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_STRONG
    }
    val promptInfo = remember(allowedAuthenticators) {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Authenticate to use secure storage")
            .setSubtitle("Protect backend credentials and local vault changes.")
            .setAllowedAuthenticators(allowedAuthenticators)
            .apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    setNegativeButtonText("Cancel")
                }
            }
            .build()
    }
    val biometricPrompt = remember(activity) {
        activity?.let { host ->
            BiometricPrompt(
                host,
                ContextCompat.getMainExecutor(context),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult,
                    ) {
                        authenticatedUntilMillis = System.currentTimeMillis() + AUTH_SESSION_TIMEOUT_MILLIS
                        authError = null
                        val action = pendingAuthAction
                        pendingAuthAction = null
                        action?.invoke()
                    }

                    override fun onAuthenticationFailed() {
                        authError = "Authentication was not recognized. No action was taken."
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        pendingAuthAction = null
                        authenticatedUntilMillis = 0L
                        authError = "Authentication ended. No action was taken."
                    }
                },
            )
        }
    }

    fun runWithAuthentication(action: () -> Unit) {
        if (pendingAuthAction != null) return
        if (System.currentTimeMillis() < authenticatedUntilMillis) {
            action()
            return
        }
        val result = BiometricManager.from(context).canAuthenticate(allowedAuthenticators)
        if (result != BiometricManager.BIOMETRIC_SUCCESS) {
            authError = when (result) {
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                    "This device has no supported biometric authentication."
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Set up strong biometrics or a device screen lock to use secure storage."
                else -> "Device authentication is unavailable. No action was taken."
            }
            return
        }
        val prompt = biometricPrompt
        if (prompt == null) {
            authError = "Secure authentication could not be opened."
            return
        }
        pendingAuthAction = action
        authError = null
        try {
            prompt.authenticate(promptInfo)
        } catch (_: IllegalArgumentException) {
            pendingAuthAction = null
            authError = "Secure authentication could not be started."
        }
    }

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
                biometricPrompt?.cancelAuthentication()
                pendingAuthAction = null
                authenticatedUntilMillis = 0L
                label = ""
                tokenDraft = ""
                secret = ""
                editLabel = ""
                editSecret = ""
                showClearTokenConfirmation = false
                deleteTarget = null
                editTarget = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            biometricPrompt?.cancelAuthentication()
            pendingAuthAction = null
            authenticatedUntilMillis = 0L
            label = ""
            tokenDraft = ""
            secret = ""
            editLabel = ""
            editSecret = ""
            showClearTokenConfirmation = false
            deleteTarget = null
            editTarget = null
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
    LaunchedEffect(vaultState.updateCompletedCount) {
        if (vaultState.updateCompletedCount > 0) {
            editTarget = null
            editLabel = ""
            editSecret = ""
        }
    }
    LaunchedEffect(state.apiTokenSaveCompletedCount) {
        if (state.apiTokenSaveCompletedCount > 0) tokenDraft = ""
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
        Box(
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
                                detail = "The API has no live status; notification emails, mobile numbers, and OTP patterns are also masked before display.",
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
                                detail = "Payments require a separate acknowledgement; Confirm is never triggered by a timer.",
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
                        title = "Backend authentication",
                        subtitle = "Optional API tokens are encrypted locally and never included in the APK.",
                    )
                }
                item {
                    VoiceCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(17.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatusPill(
                                label = if (state.hasApiToken) "Token saved securely" else "No token saved",
                                color = if (state.hasApiToken) VoiceCyan else VoiceWarning,
                            )
                            Text(
                                "The token is masked, encrypted with Android Keystore, and sent only as backend authentication. It is not logged or sent to the LLM.",
                                color = VoiceMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = tokenDraft,
                                onValueChange = { tokenDraft = it.take(MAX_API_TOKEN_LENGTH) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Backend API token") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                enabled = !state.isApiTokenSaving && !state.isApiTokenLoading,
                            )
                            Button(
                                onClick = {
                                    val token = tokenDraft
                                    runWithAuthentication {
                                        onSaveApiToken(token)
                                    }
                                },
                                enabled = tokenDraft.isNotBlank() &&
                                    !state.isApiTokenSaving &&
                                    !state.isApiTokenLoading &&
                                    pendingAuthAction == null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (state.isApiTokenSaving) {
                                    CircularProgressIndicator()
                                } else {
                                    Text("Save backend token")
                                }
                            }
                            if (state.hasApiToken) {
                                TextButton(
                                    onClick = { showClearTokenConfirmation = true },
                                    enabled = !state.isApiTokenSaving,
                                ) {
                                    Text("Remove saved token", color = VoiceDanger)
                                }
                            }
                            state.apiTokenMessage?.let {
                                Text(it, color = VoiceCyan, style = MaterialTheme.typography.bodySmall)
                            }
                            state.apiTokenError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error)
                            }
                            authError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                item {
                    SectionHeading(
                        title = "Local credential vault",
                        subtitle = "AES-GCM encrypted with an Android Keystore key. Changes and reveals require device authentication.",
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
                                "Only labels are listed. Secret values stay masked, require device authentication to reveal, and hide after 30 seconds or when the app leaves the foreground.",
                                color = VoiceMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = label,
                                onValueChange = { label = it.take(MAX_LABEL_LENGTH) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Credential label") },
                                placeholder = { Text("For example, work account") },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = secret,
                                onValueChange = { secret = it.take(MAX_SECRET_LENGTH) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Secret") },
                                placeholder = { Text("Stored encrypted on this device") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                            )
                            Button(
                                onClick = {
                                    val credentialLabel = label
                                    val credentialSecret = secret
                                    runWithAuthentication {
                                        vaultViewModel.saveCredential(credentialLabel, credentialSecret)
                                    }
                                },
                                enabled = label.isNotBlank() &&
                                    secret.isNotEmpty() &&
                                    !vaultState.isSaving &&
                                    pendingAuthAction == null &&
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
                            authError?.let {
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
                                if (vaultState.revealedSecrets.containsKey(credential.id)) {
                                    vaultViewModel.toggleSecretVisibility(credential.id)
                                } else {
                                    runWithAuthentication {
                                        vaultViewModel.toggleSecretVisibility(credential.id)
                                    }
                                }
                            },
                            onEdit = {
                                editTarget = credential
                                editLabel = credential.label
                                editSecret = ""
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
                        runWithAuthentication {
                            vaultViewModel.deleteCredential(credential.id)
                            deleteTarget = null
                        }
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

    editTarget?.let { credential ->
        AlertDialog(
            onDismissRequest = {
                editTarget = null
                editLabel = ""
                editSecret = ""
            },
            title = { Text("Update credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editLabel,
                        onValueChange = { editLabel = it.take(MAX_LABEL_LENGTH) },
                        label = { Text("Credential label") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = editSecret,
                        onValueChange = { editSecret = it.take(MAX_SECRET_LENGTH) },
                        label = { Text("New secret value") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    Text(
                        "Updating replaces the encrypted value; the old secret is never revealed.",
                        color = VoiceMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editLabel.isNotBlank() && editSecret.isNotEmpty() &&
                        vaultState.updatingId == null,
                    onClick = {
                        val updatedLabel = editLabel
                        val updatedSecret = editSecret
                        runWithAuthentication {
                            vaultViewModel.updateCredential(
                                credential.id,
                                updatedLabel,
                                updatedSecret,
                            )
                        }
                    },
                ) {
                    Text(if (vaultState.updatingId == credential.id) "Updating..." else "Update")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        editTarget = null
                        editLabel = ""
                        editSecret = ""
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showClearTokenConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearTokenConfirmation = false },
            title = { Text("Remove backend token?") },
            text = { Text("Authenticated backend requests may stop working until a token is saved again.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        runWithAuthentication {
                            onClearApiToken()
                            showClearTokenConfirmation = false
                        }
                    },
                ) {
                    Text("Remove token", color = VoiceDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearTokenConfirmation = false }) {
                    Text("Keep token")
                }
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
    onEdit: () -> Unit,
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
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Update credential",
                    )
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

private const val AUTH_SESSION_TIMEOUT_MILLIS = 60_000L
private const val MAX_API_TOKEN_LENGTH = 4_096
private const val MAX_LABEL_LENGTH = 80
private const val MAX_SECRET_LENGTH = 4_096
