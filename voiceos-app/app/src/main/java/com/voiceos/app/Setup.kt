package com.voiceos.app

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.lifecycle.compose.LifecycleResumeEffect

private class Perm(val icon: ImageVector, val title: String, val hint: String, val granted: Boolean, val open: () -> Unit)

private fun isAccessibilityOn(c: Context): Boolean {
    val mine = ComponentName(c, com.voiceos.app.service.VoiceOsAccessibilityService::class.java)
    return Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
}

@Composable
fun DeviceSetup(vm: MainViewModel) {
    val context = LocalContext.current
    // Re-checked when the app comes back to the front, instead of on a timer.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    fun open(action: String, ownApp: Boolean = false) {
        runCatching {
            context.startActivity(Intent(action).apply {
                if (ownApp) data = Uri.parse("package:${context.packageName}")
            })
        }
    }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Once refused, Android stops asking, so fall back to the settings page.
        if (!it) open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) com.voiceos.app.service.VoiceOsForegroundService.start(context)
    }
    val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val phoneState = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val answerCalls = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val manager = context.getSystemService(NotificationManager::class.java)
    val perms = remember(tick) {
        listOf(
            Perm(Icons.Rounded.Mic, "Microphone", "Voice input and the foreground voice bridge",
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            },
            Perm(Icons.Rounded.Event, "Calendar", "Read upcoming events for schedule assistance",
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                calendar.launch(Manifest.permission.READ_CALENDAR)
            },
            Perm(Icons.Rounded.PhoneInTalk, "Call state", "Detect incoming and active calls when enabled",
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                phoneState.launch(Manifest.permission.READ_PHONE_STATE)
            },
            Perm(Icons.Rounded.Call, "Answer or reject calls", "Only used when you explicitly request a call action",
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                answerCalls.launch(Manifest.permission.ANSWER_PHONE_CALLS)
            },
            Perm(Icons.Rounded.AccessibilityNew, "Accessibility", "Read the screen, tap and type",
                isAccessibilityOn(context)) { open(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            Perm(Icons.Rounded.NotificationsActive, "Notification access", "Receive and reply to messages",
                manager.isNotificationListenerAccessGranted(ComponentName(context, com.voiceos.app.service.VoiceOsNotificationListener::class.java))) {
                open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
            Perm(Icons.Rounded.BatteryFull, "Unrestricted battery", "Stay connected in the background",
                context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
                open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true) },
            Perm(Icons.Rounded.Notifications, "App notifications", "Show the connection status",
                manager.areNotificationsEnabled()) {
                if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                else open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) },
            Perm(Icons.Rounded.PictureInPictureAlt, "Floating window", "Use the assistant over other apps",
                Settings.canDrawOverlays(context)) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) },
        )
    }
    val done = perms.count { it.granted }
    Section(Icons.Rounded.PhoneAndroid, "Phone control") {
        Text(if (done == perms.size) "Everything is set up" else "$done of ${perms.size} ready",
            style = MaterialTheme.typography.bodyMedium)
        val progress = animateFloatAsState(done / perms.size.toFloat(), tween(400), label = "setup")
        LinearProgressIndicator(progress = { progress.value }, Modifier.fillMaxWidth())
        perms.forEachIndexed { index, p ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 54.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = p.open)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(p.icon)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.title, fontWeight = FontWeight.SemiBold)
                    Text(p.hint, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p.granted) Icon(Icons.Rounded.CheckCircle, "Allowed", Modifier.size(28.dp), tint = Color(0xFF22C55E))
                else FilledTonalButton(p.open) { Text("Allow") }
            }
        }
    }
    Section(Icons.Rounded.RecordVoiceOver, "Voice language") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("en-IN" to "English (India)", "hi-IN" to "Hindi").forEach { (code, name) ->
                val picked = vm.language == code
                FilterChip(picked, { if (!picked) vm.cycleLanguage() }, { Text(name) },
                    leadingIcon = if (picked) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null)
            }
        }
    }
}

