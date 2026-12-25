package com.voiceos.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voiceos.app.data.AppPreferences
import com.voiceos.app.data.AppState
import com.voiceos.app.data.InsightDto
import com.voiceos.app.data.OrbState
import com.voiceos.app.data.VoiceOsApiClient
import com.voiceos.app.data.VoiceUiSnapshot
import com.voiceos.app.service.OverlayBubbleService
import com.voiceos.app.service.VoiceOsForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BgDark = Color(0xFF070A12)
private val CardDark = Color(0xFF111827)
private val CardBorder = Color(0xFF1E293B)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentIndigo = Color(0xFF6366F1)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)
private val SafeGreen = Color(0xFF4ADE80)
private val WarnAmber = Color(0xFFF59E0B)
private val DangerRed = Color(0xFFEF4444)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceOsApp(
    prefs: AppPreferences,
    api: VoiceOsApiClient,
    onSpeakRequested: () -> Unit,
    onSpeakText: (String) -> Unit
) {
    val snap by AppState.snapshot.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }

    // Periodic health & insights refresh
    LaunchedEffect(Unit) {
        while (true) {
            api.health().onSuccess { h ->
                AppState.update {
                    it.copy(
                        backendConnected = true,
                        remoteWsConnected = h.remote_connected,
                        executionMode = h.execution_mode,
                        deviceName = h.device,
                        appsCached = h.apps_cached
                    )
                }
            }.onFailure {
                AppState.update { it.copy(backendConnected = false) }
            }
            api.getInsights().onSuccess { list ->
                AppState.update { it.copy(insights = list) }
            }
            api.getContext().onSuccess { ctx ->
                AppState.update { it.copy(upcomingCalendar = ctx.upcoming_calendar) }
            }
            delay(6000L)
        }
    }

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0B1020), tonalElevation = 0.dp) {
                val items = listOf(
                    Triple(0, "Voice", Icons.Rounded.Mic),
                    Triple(1, "Insights", Icons.Rounded.NotificationsActive),
                    Triple(2, "Context", Icons.Rounded.Dashboard),
                    Triple(3, "Settings", Icons.Rounded.Settings)
                )
                items.forEach { (idx, label, icon) ->
                    NavigationBarItem(
                        selected = tab == idx,
                        onClick = { tab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentCyan,
                            selectedTextColor = AccentCyan,
                            indicatorColor = AccentCyan.copy(alpha = 0.14f),
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(modifier = Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> VoiceHomeScreen(
                    snap = snap,
                    onSpeak = onSpeakRequested,
                    onSendText = { text ->
                        AppState.update { it.copy(lastUserText = text, orbState = OrbState.THINKING) }
                        scope.launch {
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
                                onSpeakText(res.spoken_text)
                            }.onFailure {
                                AppState.update {
                                    it.copy(
                                        lastSpokenText = "Cannot reach PC backend at ${prefs.backendUrl}",
                                        orbState = OrbState.ERROR
                                    )
                                }
                            }
                        }
                    },
                    onToggleBubble = {
                        if (Settings.canDrawOverlays(context)) {
                            if (snap.overlayVisible) OverlayBubbleService.stop(context)
                            else OverlayBubbleService.start(context)
                        } else {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            )
                        }
                    }
                )
                1 -> InsightsScreen(
                    insights = snap.insights,
                    onApprove = { id ->
                        scope.launch {
                            api.approveInsight(id).onSuccess { res ->
                                AppState.setInsightStatus(id, "executed")
                                onSpeakText(res.spoken_text)
                            }
                        }
                    },
                    onDismiss = { id ->
                        scope.launch {
                            api.dismissInsight(id).onSuccess { res ->
                                AppState.setInsightStatus(id, "dismissed")
                                onSpeakText(res.spoken_text)
                            }
                        }
                    }
                )
                2 -> ContextScreen(snap = snap)
                3 -> SettingsScreen(prefs = prefs, api = api, context = context)
            }
        }
    }

    if (snap.awaitingConfirmation) {
        ConfirmationSheet(
            prompt = snap.confirmationPrompt,
            isPayment = snap.isPaymentConfirmation,
            onConfirm = {
                scope.launch {
                    api.confirmAction().onSuccess { res ->
                        AppState.update { it.copy(awaitingConfirmation = false, lastSpokenText = res.spoken_text, orbState = OrbState.IDLE) }
                        onSpeakText(res.spoken_text)
                    }
                }
            },
            onCancel = {
                scope.launch {
                    api.cancelAction().onSuccess { res ->
                        AppState.update { it.copy(awaitingConfirmation = false, lastSpokenText = res.spoken_text, orbState = OrbState.IDLE) }
                        onSpeakText(res.spoken_text)
                    }
                }
            }
        )
    }
}

@Composable
private fun VoiceHomeScreen(
    snap: VoiceUiSnapshot,
    onSpeak: () -> Unit,
    onSendText: (String) -> Unit,
    onToggleBubble: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val inf = rememberInfiniteTransition(label = "home_orb")
    val ringScale by inf.animateFloat(
        initialValue = 1f,
        targetValue = if (snap.orbState == OrbState.LISTENING || snap.orbState == OrbState.SPEAKING) 1.35f else 1.12f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ring"
    )
    val orbScale by inf.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orb"
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top status pill + floating bubble button
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CardDark)
                    .border(1.dp, CardBorder, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                snap.remoteWsConnected -> SafeGreen
                                snap.backendConnected -> WarnAmber
                                else -> DangerRed
                            }
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        snap.remoteWsConnected -> "Zero-ADB Live"
                        snap.backendConnected -> "Backend (${snap.executionMode})"
                        else -> "Offline"
                    },
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            OutlinedButton(
                onClick = onToggleBubble,
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp), tint = AccentCyan)
                Spacer(Modifier.width(6.dp))
                Text(if (snap.overlayVisible) "Hide Bubble" else "AirPods Bubble", color = AccentCyan, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.weight(1f))

        // Glowing AirPods-style central orb
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .scale(ringScale)
                    .clip(CircleShape)
                    .background(AccentCyan.copy(alpha = 0.08f))
                    .border(1.dp, AccentCyan.copy(alpha = 0.25f), CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .scale(orbScale)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            when (snap.orbState) {
                                OrbState.LISTENING -> listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFF1E1B4B))
                                OrbState.THINKING -> listOf(Color(0xFFA855F7), Color(0xFF3B82F6), Color(0xFF0F172A))
                                OrbState.SPEAKING -> listOf(Color(0xFF2DD4BF), Color(0xFF0EA5E9), Color(0xFF0F172A))
                                OrbState.CONFIRM_REQUIRED -> listOf(WarnAmber, DangerRed, Color(0xFF450A0A))
                                OrbState.ERROR -> listOf(DangerRed, Color(0xFF7F1D1D), Color(0xFF1F0A0A))
                                OrbState.IDLE -> listOf(Color(0xFF60A5FA), Color(0xFF818CF8), Color(0xFF1E293B))
                            }
                        )
                    )
                    .border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onSpeak() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Speak command", tint = Color.White, modifier = Modifier.size(44.dp))
            }
        }

        Text(
            text = when (snap.orbState) {
                OrbState.LISTENING -> "Listening..."
                OrbState.THINKING -> "Executing on phone..."
                OrbState.SPEAKING -> "Speaking..."
                OrbState.CONFIRM_REQUIRED -> "Waiting for confirmation"
                OrbState.ERROR -> "Connection issue"
                OrbState.IDLE -> "Tap the orb to speak"
            },
            color = AccentCyan,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(Modifier.height(18.dp))

        // 1-sentence calm response card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(CardDark)
                .border(1.dp, CardBorder, RoundedCornerShape(24.dp))
                .padding(18.dp)
        ) {
            if (snap.lastUserText.isNotBlank()) {
                Text("\"${snap.lastUserText}\"", color = TextMuted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
            }
            Text(snap.lastSpokenText, color = TextPrimary, fontSize = 16.sp, lineHeight = 23.sp)
        }

        Spacer(Modifier.height(14.dp))

        // Quick dialect chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "Battery kitni hai?",
                "Wi-Fi network check karo",
                "Power saving on karo",
                "PhonePe pe 500 transfer karo"
            ).forEach { chip ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardDark)
                        .border(1.dp, CardBorder, RoundedCornerShape(50))
                        .clickable { onSendText(chip) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(chip, color = TextPrimary, fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.weight(1f))

        // Sleek AirPods-inspired prompt bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(CardDark)
                .border(1.dp, Brush.linearGradient(listOf(AccentCyan.copy(0.45f), AccentIndigo.copy(0.45f))), RoundedCornerShape(28.dp))
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask in any language...", color = TextMuted, fontSize = 14.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )
            IconButton(
                onClick = {
                    val trimmed = inputText.trim()
                    if (trimmed.isNotEmpty()) {
                        onSendText(trimmed)
                        inputText = ""
                    } else onSpeak()
                },
                modifier = Modifier.size(44.dp).clip(CircleShape).background(AccentIndigo)
            ) {
                Icon(
                    imageVector = if (inputText.isNotBlank()) Icons.Rounded.Send else Icons.Rounded.Mic,
                    contentDescription = "Send",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun InsightsScreen(
    insights: List<InsightDto>,
    onApprove: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
        Text("Proactive Insights", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Live OS events correlated with your calendar & safety rules", color = TextMuted, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        if (insights.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No proactive alerts yet.\nNotifications, calls, alarms & reminders appear here.", color = TextMuted, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(insights, key = { it.insight_id }) { item ->
                    InsightCard(item = item, onApprove = { onApprove(item.insight_id) }, onDismiss = { onDismiss(item.insight_id) })
                }
            }
        }
    }
}

@Composable
private fun InsightCard(item: InsightDto, onApprove: () -> Unit, onDismiss: () -> Unit) {
    val badgeColor = when {
        item.is_scam_warning -> DangerRed
        item.is_payment || item.autonomy_level == "L3_gate" -> WarnAmber
        item.urgency == "critical" -> DangerRed
        item.autonomy_level == "L1_auto" -> SafeGreen
        else -> AccentCyan
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardDark)
            .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = when {
                    item.is_scam_warning -> Icons.Rounded.Warning
                    item.event_type == "call_state" -> Icons.Rounded.Call
                    item.is_payment -> Icons.Rounded.Security
                    else -> Icons.Rounded.AutoAwesome
                },
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (item.is_scam_warning) "SCAM WARNING" else "${item.event_type.uppercase()} • ${item.autonomy_level}",
                color = badgeColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(item.spoken_brief, color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp)
        if (item.status == "pending" && !item.is_scam_warning) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Text(
                        when (item.suggested_action.dismiss_action_type) {
                            "reject_call" -> "Decline"
                            "snooze_alarm" -> "Snooze 10m"
                            else -> "Dismiss"
                        },
                        color = TextPrimary
                    )
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (item.is_payment) WarnAmber else AccentIndigo)
                ) {
                    Text(
                        when (item.suggested_action.action_type) {
                            "answer_call" -> "Answer"
                            "call_back" -> "Call Back"
                            "stop_alarm" -> "Stop"
                            "reply_notification" -> "Send Reply"
                            else -> "Approve"
                        },
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ContextScreen(snap: VoiceUiSnapshot) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Live Phone Context", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Signals streamed over Zero-ADB WebSocket", color = TextMuted, fontSize = 13.sp)

        StatusRow(Icons.Rounded.BatteryChargingFull, "Battery", if (snap.batteryLevel >= 0) "${snap.batteryLevel}% ${if (snap.batteryCharging) "(Charging)" else ""}" else "Waiting for signal")
        StatusRow(Icons.Rounded.Wifi, "Network", snap.networkStatus)
        StatusRow(Icons.Rounded.Security, "Privacy Shield", "PIIGuard ON • Password Masking ON")

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Upcoming 24h Calendar", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        if (snap.upcomingCalendar.isEmpty()) {
            Text("No upcoming events synced yet.", color = TextMuted, fontSize = 13.sp)
        } else {
            snap.upcomingCalendar.forEach { evt ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardDark).border(1.dp, CardBorder, RoundedCornerShape(16.dp)).padding(14.dp)) {
                    Text(evt.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    if (evt.location.isNotBlank()) Text(evt.location, color = TextMuted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun StatusRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardDark).border(1.dp, CardBorder, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, color = TextMuted, fontSize = 12.sp)
            Text(value, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SettingsScreen(prefs: AppPreferences, api: VoiceOsApiClient, context: Context) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(prefs.backendUrl) }
    var token by remember { mutableStateOf(prefs.authToken) }
    var lang by remember { mutableStateOf(prefs.language) }
    var quiet by remember { mutableStateOf(prefs.quietHours) }
    var autoSaver by remember { mutableStateOf(prefs.autoPowerSaver) }
    var emergency by remember { mutableStateOf(prefs.emergencyContact) }
    var savedMsg by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings & OS Permissions", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("PC Backend URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("API Auth Token (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = lang, onValueChange = { lang = it }, label = { Text("Language (Hinglish / Hindi / Marathi / English)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = emergency, onValueChange = { emergency = it }, label = { Text("Emergency Contact Number") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Quiet Hours (11 PM – 7 AM)", color = TextPrimary)
            Switch(checked = quiet, onCheckedChange = { quiet = it })
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Auto Power Saver (≤15% battery)", color = TextPrimary)
            Switch(checked = autoSaver, onCheckedChange = { autoSaver = it })
        }

        Button(
            onClick = {
                prefs.backendUrl = url
                prefs.authToken = token
                prefs.language = lang
                prefs.quietHours = quiet
                prefs.autoPowerSaver = autoSaver
                prefs.emergencyContact = emergency
                VoiceOsForegroundService.stop(context)
                VoiceOsForegroundService.start(context)
                scope.launch {
                    api.savePreferences(mapOf(
                        "language" to lang,
                        "quiet_hours" to if (quiet) "on" else "off",
                        "auto_power_saver" to if (autoSaver) "on" else "off",
                        "emergency_contact" to emergency
                    ))
                }
                savedMsg = "Saved & reconnecting Zero-ADB bridge!"
            },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentIndigo)
        ) {
            Text("Save & Reconnect", fontWeight = FontWeight.SemiBold)
        }
        if (savedMsg.isNotBlank()) Text(savedMsg, color = SafeGreen, fontSize = 12.sp)

        Spacer(Modifier.height(6.dp))
        Text("Required Android Permissions", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        PermButton("Enable Accessibility Control") { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        PermButton("Enable Notification Access") { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        PermButton("Allow AirPods Floating Bubble") {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        }
        PermButton("Disable Battery Optimization") {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

@Composable
private fun PermButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Text(label, color = AccentCyan)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmationSheet(
    prompt: String,
    isPayment: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    var secondsLeft by remember { mutableIntStateOf(60) }
    LaunchedEffect(prompt) {
        secondsLeft = 60
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        }
        onCancel()
    }

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF101522)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Security, contentDescription = null, tint = if (isPayment) DangerRed else WarnAmber, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                if (isPayment) "Payment Gateway Guard" else "Confirm Action",
                color = TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(prompt, color = TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center)
            if (isPayment) {
                Spacer(Modifier.height(8.dp))
                Text("Protected UPI PIN / biometric steps remain manual.", color = TextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { secondsLeft / 60f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                color = if (isPayment) DangerRed else WarnAmber
            )
            Spacer(Modifier.height(6.dp))
            Text("Expires in ${secondsLeft}s", color = TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(16.dp)) {
                    Text("Cancel", color = TextPrimary)
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (isPayment) DangerRed else AccentIndigo)
                ) {
                    Text("Confirm", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
