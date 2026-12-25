package com.voiceos.app.ui.notifications

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.ui.EventStreamState
import com.voiceos.app.ui.VoiceOsUiState
import com.voiceos.app.ui.components.SectionHeading
import com.voiceos.app.ui.components.StatusPill
import com.voiceos.app.ui.components.VoiceCard
import com.voiceos.app.ui.theme.VoiceAccent
import com.voiceos.app.ui.theme.VoiceBackground
import com.voiceos.app.ui.theme.VoiceCyan
import com.voiceos.app.ui.theme.VoiceMuted
import com.voiceos.app.ui.theme.VoiceSurfaceRaised
import java.util.Date

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun NotificationsScreen(
    state: VoiceOsUiState,
    onReconnect: () -> Unit,
    onReplyByVoice: (String) -> Unit,
) {
    Scaffold(
        containerColor = VoiceBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Notifications", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Redacted updates from your agent",
                            color = VoiceMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onReconnect,
                        enabled = state.eventStreamState != EventStreamState.CONNECTING,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reconnect notifications")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = VoiceBackground),
            )
        },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 10.dp,
                bottom = 22.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatusPill(
                        label = when (state.eventStreamState) {
                            EventStreamState.CONNECTING -> "Connecting to agent"
                            EventStreamState.CONNECTED -> "Live connection"
                            EventStreamState.DISCONNECTED -> "Connection unavailable"
                        },
                        color = if (state.eventStreamState == EventStreamState.CONNECTED) {
                            VoiceCyan
                        } else {
                            VoiceAccent
                        },
                    )
                    state.notificationError?.let { message ->
                        VoiceCard {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(message, color = MaterialTheme.colorScheme.error)
                                Button(onClick = onReconnect) { Text("Retry connection") }
                            }
                        }
                    }
                }
            }

            if (state.notifications.isEmpty()) {
                item {
                    EmptyNotifications(
                        connected = state.eventStreamState == EventStreamState.CONNECTED,
                    )
                }
            } else {
                items(state.notifications, key = { it.id }) { notification ->
                    NotificationCard(
                        notification = notification,
                        onReplyByVoice = { appName -> onReplyByVoice(appName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNotifications(connected: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 52.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(76.dp),
            shape = CircleShape,
            color = VoiceSurfaceRaised,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Notifications,
                    contentDescription = null,
                    tint = VoiceAccent,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Text(
            if (connected) "You're all caught up" else "Waiting for your agent",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            if (connected) {
                "Redacted notifications will appear here when the backend sends them."
            } else {
                "Connect the backend to receive its live, redacted notification feed."
            },
            color = VoiceMuted,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun NotificationCard(
    notification: BackendNotification,
    onReplyByVoice: (String) -> Unit,
) {
    val context = LocalContext.current
    val packageManager = context.packageManager
    val applicationInfo = remember(notification.appPackage) {
        if (notification.appPackage.isBlank()) {
            null
        } else {
            try {
                packageManager.getApplicationInfo(notification.appPackage, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }
    val appName = remember(applicationInfo, notification.appPackage) {
        applicationInfo?.let { packageManager.getApplicationLabel(it).toString() }
            ?: notification.appPackage.substringAfterLast('.')
                .replaceFirstChar { it.uppercase() }
                .ifBlank { "Unknown app" }
    }
    val appIcon = remember(applicationInfo) {
        applicationInfo?.let { loadAppIcon(packageManager, it) }
    }

    VoiceCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = VoiceSurfaceRaised,
                ) {
                    if (appIcon != null) {
                        Image(
                            bitmap = appIcon,
                            contentDescription = "$appName icon",
                            modifier = Modifier
                                .padding(7.dp)
                                .clip(CircleShape),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = "$appName icon",
                                tint = VoiceAccent,
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(appName, style = MaterialTheme.typography.titleMedium)
                    if (notification.appPackage.isNotBlank()) {
                        Text(
                            notification.appPackage,
                            color = VoiceMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text(
                    DateFormat.getTimeFormat(context).format(Date(notification.receivedAtMillis)),
                    color = VoiceMuted,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                notification.redactedSummary,
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(
                onClick = { onReplyByVoice(appName) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reply by voice")
            }
        }
    }
}

private fun loadAppIcon(
    packageManager: PackageManager,
    applicationInfo: ApplicationInfo,
) = try {
    packageManager.getApplicationIcon(applicationInfo.packageName)
        .toBitmap(width = 56, height = 56)
        .asImageBitmap()
} catch (_: PackageManager.NameNotFoundException) {
    null
}
