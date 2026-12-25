package com.voiceos.app.ui.confirmation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.voiceos.app.ui.VoiceOsUiState

@Composable
fun ConfirmationScreen(
    state: VoiceOsUiState,
    onRefresh: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    LaunchedEffect(Unit) {
        onRefresh()
    }

    val hasPendingConfirmation = state.health?.awaitingConfirmation == true
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Action confirmation", style = MaterialTheme.typography.headlineMedium)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (hasPendingConfirmation) {
                        "The backend reports a pending action."
                    } else {
                        "There is no pending confirmation reported by the backend."
                    },
                )
                state.reply?.takeIf { it.isPayment }?.let {
                    Text(
                        "Payment-related action: complete any PIN or biometric step manually.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = onConfirm,
            enabled = hasPendingConfirmation && !state.isSubmitting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Confirm with backend")
        }
        OutlinedButton(
            onClick = onCancel,
            enabled = hasPendingConfirmation && !state.isSubmitting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Cancel with backend")
        }
    }
}
