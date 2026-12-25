package com.voiceos.app.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SecurityScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Security", style = MaterialTheme.typography.headlineMedium)
        Text("Backend authentication is optional and follows API_AUTH_TOKEN configuration.")
        Text("For local debug builds, VOICEOS_API_TOKEN can supply the bearer token.")
        Text("Cleartext HTTP is enabled only in the debug manifest for local development.")
        Text(
            "Credential vault and live security controls are not implemented in Phase 1; " +
                "this app does not collect or store credentials.",
        )
    }
}
