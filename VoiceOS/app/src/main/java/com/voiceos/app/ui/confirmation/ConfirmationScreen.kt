package com.voiceos.app.ui.confirmation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.voiceos.app.ui.VoiceOsUiState
import com.voiceos.app.ui.components.VoiceCard
import com.voiceos.app.ui.theme.VoiceDanger
import com.voiceos.app.ui.theme.VoiceMuted
import com.voiceos.app.ui.theme.VoiceText
import com.voiceos.app.ui.theme.VoiceWarning
import kotlinx.coroutines.delay

private const val CONFIRMATION_TTL_SECONDS = 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmationBottomSheet(
    state: VoiceOsUiState,
    onConfirm: (paymentAcknowledged: Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pendingSince = state.pendingConfirmationSinceMillis ?: System.currentTimeMillis()
    var remainingSeconds by remember(pendingSince) {
        mutableIntStateOf(CONFIRMATION_TTL_SECONDS)
    }
    var paymentAcknowledged by remember(pendingSince) { mutableStateOf(false) }

    LaunchedEffect(pendingSince) {
        while (remainingSeconds > 0) {
            val elapsed = ((System.currentTimeMillis() - pendingSince) / 1_000L).toInt()
            remainingSeconds = (CONFIRMATION_TTL_SECONDS - elapsed).coerceIn(0, 60)
            if (remainingSeconds > 0) delay(1_000)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "Review this action",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "Your agent is waiting for your explicit decision.",
                    color = VoiceMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            VoiceCard {
                Text(
                    text = state.reply
                        ?.takeIf { it.awaitingConfirmation }
                        ?.spokenText
                        ?.takeIf(String::isNotBlank)
                        ?: "The backend requires confirmation before continuing.",
                    modifier = Modifier.padding(18.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            if (state.reply?.isPayment == true) {
                VoiceCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = VoiceWarning,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Payment safety check", color = VoiceWarning)
                                Text(
                                    "Never share your UPI PIN or OTP. Complete any bank or biometric step yourself.",
                                    color = VoiceMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = paymentAcknowledged,
                                onCheckedChange = { paymentAcknowledged = it },
                            )
                            Text(
                                "I reviewed this payment action.",
                                color = VoiceText,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Confirmation window", color = VoiceMuted)
                    Text(
                        if (remainingSeconds > 0) "${remainingSeconds}s remaining" else "Window elapsed",
                        color = if (remainingSeconds > 0) VoiceWarning else VoiceDanger,
                    )
                }
                LinearProgressIndicator(
                    progress = { remainingSeconds / CONFIRMATION_TTL_SECONDS.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                    color = VoiceWarning,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Text(
                    "This countdown starts when the app sees the pending action. The backend remains authoritative; this timer never confirms or cancels anything.",
                    color = VoiceMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (state.error != null) {
                Text(state.error, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { onConfirm(paymentAcknowledged) },
                enabled = state.pendingConfirmation &&
                    !state.isSubmitting &&
                    (state.reply?.isPayment != true || paymentAcknowledged),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator()
                } else {
                    Text("Confirm action")
                }
            }
            OutlinedButton(
                onClick = onCancel,
                enabled = state.pendingConfirmation && !state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Cancel action")
            }
        }
    }
}
