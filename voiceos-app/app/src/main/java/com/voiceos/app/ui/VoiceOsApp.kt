package com.voiceos.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voiceos.app.data.AppPreferences
import com.voiceos.app.data.AppState
import com.voiceos.app.data.ChatMsg
import com.voiceos.app.data.InsightDto
import com.voiceos.app.data.OrbState
import com.voiceos.app.data.VoiceOsApiClient
import com.voiceos.app.data.VoiceUiSnapshot
import com.voiceos.app.service.OverlayBubbleService
import com.voiceos.app.service.VoiceOsForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Violet = Color(0xFF7C5CFF)
private val Cyan = Color(0xFF22D3EE)
private val Pink = Color(0xFFFF6FB5)
private val SafeGreen = Color(0xFF34D399)
private val WarnAmber = Color(0xFFF59E0B)
private val DangerRose = Color(0xFFFB7185)
private val AccentGradient = Brush.linearGradient(listOf(Violet, Color(0xFF22A7EE)))

/** Ambient glowing backdrop inspired by frosted-glass assistant UIs. */
private fun Modifier.backdrop(base: Color) = background(base).drawBehind {
    fun glow(color: Color, x: Float, y: Float) {
        val center = Offset(size.width * x, size.height * y)
        val r = size.width * 0.85f
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent), center, r), r, center)
    }
    glow(Violet, 0f, 0.14f)
    glow(Cyan, 1f, 0.52f)
    glow(Pink, 0.15f, 0.94f)
}

/** Frosted-glass container with a light-catching gradient border. */
@Composable
private fun Glass(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    solid: Boolean = false,
    content: @Composable () -> Unit
) {
    val dark = MaterialTheme.colorScheme.background.red < 0.5f
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(radius),
        color = if (solid) MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        else Color.White.copy(alpha = if (dark) 0.08f else 0.58f),
        shadowElevation = if (solid) 10.dp else 0.dp,
        contentColor = MaterialTheme.colorScheme.onBackground,
        border = BorderStroke(
            if (solid) 1.5.dp else 1.dp,
            Brush.linearGradient(
                if (solid) listOf(Violet.copy(alpha = 0.8f), Cyan.copy(alpha = 0.6f))
                else listOf(Color.White.copy(alpha = if (dark) 0.32f else 0.95f), Color.White.copy(alpha = 0.06f))
            )
        ),
        content = content
    )
}

@Composable
private fun GlassSection(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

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

    val colorScheme = if (snap.darkTheme) {
        darkColorScheme(
            primary = Color(0xFFB4A2FF),
            background = Color(0xFF0B0B1A),
            surface = Color(0xFF17172B),
            onBackground = Color(0xFFF8FAFC),
            onSurface = Color(0xFFF8FAFC)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF5B3FE0),
            background = Color(0xFFF2F1FF),
            surface = Color.White,
            onBackground = Color(0xFF0F172A),
            onSurface = Color(0xFF0F172A)
        )
    }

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
            api.getMemory().onSuccess { mem ->
                AppState.update {
                    it.copy(
                        memoryTurns = mem.turns.map { t -> ChatMsg(t.text, t.role == "user") },
                        statusWord = mem.status.word,
                        statusDetail = mem.status.detail
                    )
                }
            }
            delay(6000L)
        }
    }

    MaterialTheme(colorScheme = colorScheme) {
        Box(Modifier.fillMaxSize().backdrop(MaterialTheme.colorScheme.background)) {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                topBar = {
                    Row(
                        Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Voice OS", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("Your phone, hands-free", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f))
                        }
                        Glass(radius = 50.dp) {
                            IconButton({
                                if (Settings.canDrawOverlays(context)) {
                                    if (snap.overlayVisible) OverlayBubbleService.stop(context)
                                    else OverlayBubbleService.start(context)
                                } else {
                                    context.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                    )
                                }
                            }) {
                                Icon(Icons.Rounded.PictureInPictureAlt, "AirPods floating bubble")
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Glass(radius = 50.dp) {
                            IconButton({ AppState.toggleTheme() }) {
                                Crossfade(snap.darkTheme, label = "theme") { dark ->
                                    Icon(if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, "Switch theme")
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    Glass(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), 32.dp, solid = true) {
                        NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                            listOf(
                                Triple(0, "Voice", Icons.Rounded.Mic),
                                Triple(1, "Insights", Icons.Rounded.NotificationsActive),
                                Triple(2, "Context", Icons.Rounded.Dashboard),
                                Triple(3, "Settings", Icons.Rounded.Settings)
                            ).forEach { (idx, label, icon) ->
                                NavigationBarItem(
                                    selected = tab == idx,
                                    onClick = { tab = idx },
                                    icon = { Icon(icon, label) },
                                    label = { Text(label, fontSize = 11.sp) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Violet,
                                        selectedTextColor = Violet,
                                        indicatorColor = Violet.copy(alpha = 0.14f)
                                    )
                                )
                            }
                        }
                    }
                }
            ) { pad ->
                Box(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp)) {
                    when (tab) {
                        0 -> VoiceHomeScreen(
                            snap = snap,
                            onSpeak = onSpeakRequested,
                            onSendText = { text ->
                                AppState.addMessage(text, mine = true)
                                AppState.update { it.copy(orbState = OrbState.THINKING) }
                                scope.launch {
                                    api.sendCommand(text).onSuccess { res ->
                                        AppState.addMessage(res.spoken_text, mine = false)
                                        AppState.update {
                                            it.copy(
                                                awaitingConfirmation = res.awaiting_confirmation,
                                                isPaymentConfirmation = res.is_payment,
                                                confirmationPrompt = if (res.awaiting_confirmation) res.spoken_text else "",
                                                orbState = if (res.awaiting_confirmation) OrbState.CONFIRM_REQUIRED else OrbState.IDLE
                                            )
                                        }
                                        onSpeakText(res.spoken_text)
                                    }.onFailure {
                                        val err = "Cannot reach PC backend at ${prefs.backendUrl}"
                                        AppState.addMessage(err, mine = false)
                                        AppState.update { it.copy(orbState = OrbState.ERROR) }
                                    }
                                }
                            }
                        )
                        1 -> InsightsScreen(
                            insights = snap.insights,
                            onApprove = { id ->
                                scope.launch {
                                    api.approveInsight(id).onSuccess { res ->
                                        val nextStatus = when {
                                            res.awaiting_confirmation -> "awaiting_confirmation"
                                            res.ok -> "executed"
                                            else -> "failed"
                                        }
                                        AppState.setInsightStatus(id, nextStatus)
                                        AppState.addMessage(res.spoken_text, mine = false)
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
                        2 -> ContextScreen(
                            snap = snap,
                            onClearMemory = {
                                scope.launch {
                                    api.clearMemory().onSuccess {
                                        AppState.update { it.copy(memoryTurns = emptyList()) }
                                    }
                                }
                            }
                        )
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
                                AppState.addMessage(res.spoken_text, mine = false)
                                AppState.update { it.copy(awaitingConfirmation = false, orbState = OrbState.IDLE) }
                                onSpeakText(res.spoken_text)
                            }
                        }
                    },
                    onCancel = {
                        scope.launch {
                            api.cancelAction().onSuccess { res ->
                                AppState.addMessage(res.spoken_text, mine = false)
                                AppState.update { it.copy(awaitingConfirmation = false, orbState = OrbState.IDLE) }
                                onSpeakText(res.spoken_text)
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun VoiceHomeScreen(
    snap: VoiceUiSnapshot,
    onSpeak: () -> Unit,
    onSendText: (String) -> Unit
) {
    var typed by remember { mutableStateOf("") }
    val thinking = snap.orbState == OrbState.THINKING
    val online = snap.remoteWsConnected || snap.backendConnected
    val list = rememberLazyListState()

    LaunchedEffect(snap.messages.size, thinking) {
        val count = snap.messages.size + if (thinking) 1 else 0
        if (count > 0) list.animateScrollToItem(count - 1)
    }

    val inf = rememberInfiniteTransition(label = "orb_pulse")
    val pulse by inf.animateFloat(
        initialValue = 0.96f,
        targetValue = if (snap.orbState == OrbState.LISTENING || snap.orbState == OrbState.SPEAKING) 1.12f else 1.04f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Box(Modifier.size(8.dp).background(if (online) SafeGreen else DangerRose, CircleShape))
            Text(
                text = when {
                    thinking -> "  ${snap.statusWord}…"
                    snap.remoteWsConnected -> "  Connected · Zero-ADB"
                    snap.backendConnected -> "  Connected · ${snap.executionMode}"
                    else -> "  Disconnected from PC"
                },
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (snap.messages.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                Arrangement.Center,
                Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .padding(16.dp)
                        .size(134.dp)
                        .scale(pulse)
                        .clip(CircleShape)
                        .background(AccentGradient)
                        .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable { onSpeak() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (snap.orbState == OrbState.LISTENING) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                        "Speak",
                        Modifier.size(56.dp),
                        tint = Color.White
                    )
                }
                Text("How can I help?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Tap the mic or type in any language",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                list,
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(snap.messages) { ChatBubble(it) }
                if (thinking) item { ThinkingBubble(snap.statusWord) }
            }
        }

        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
            QuickChip(Icons.Rounded.BatteryChargingFull, "Battery check karo") { onSendText("Battery check karo") }
            QuickChip(Icons.Rounded.NotificationsOff, "Power saving on karo") { onSendText("Power saving on karo") }
            QuickChip(Icons.AutoMirrored.Rounded.Chat, "Wi-Fi check karo") { onSendText("Wi-Fi network check karo") }
        }

        Spacer(Modifier.height(6.dp))
        Glass(Modifier.fillMaxWidth().padding(bottom = 4.dp), 32.dp, solid = true) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = typed,
                    onValueChange = { typed = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text(if (snap.orbState == OrbState.LISTENING) "Listening…" else "Message Voice OS") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    )
                )
                FilledIconButton(
                    onClick = {
                        if (typed.isBlank()) onSpeak()
                        else {
                            onSendText(typed.trim())
                            typed = ""
                        }
                    },
                    modifier = Modifier.size(48.dp),
                    enabled = !thinking
                ) {
                    Icon(
                        if (typed.isNotBlank()) Icons.AutoMirrored.Rounded.Send
                        else if (snap.orbState == OrbState.LISTENING) Icons.Rounded.GraphicEq
                        else Icons.Rounded.Mic,
                        if (typed.isBlank()) "Speak" else "Send"
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Glass(radius = 50.dp) {
        Row(
            Modifier.clickable { onClick() }.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ChatBubble(msg: ChatMsg) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (msg.mine) Alignment.End else Alignment.Start) {
        if (msg.mine) {
            Text(
                msg.text,
                Modifier
                    .widthIn(max = 280.dp)
                    .clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp))
                    .background(AccentGradient)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                color = Color.White
            )
        } else {
            Text(
                "Voice OS",
                Modifier.padding(start = 6.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Glass(Modifier.widthIn(max = 300.dp), 20.dp) {
                Text(msg.text, Modifier.padding(horizontal = 16.dp, vertical = 11.dp))
            }
        }
    }
}

@Composable
private fun ThinkingBubble(statusWord: String) {
    Glass(radius = 28.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 2.dp, color = Cyan)
                Icon(Icons.Rounded.Psychology, null, Modifier.size(20.dp), tint = Violet)
            }
            Text("  ${if (statusWord.isNotBlank() && statusWord != "Idle") statusWord else "Thinking"}…  ")
        }
    }
}

@Composable
private fun InsightsScreen(
    insights: List<InsightDto>,
    onApprove: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    if (insights.isEmpty()) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text("You're all caught up", style = MaterialTheme.typography.titleMedium)
            Text("Calls, alarms, reminders & alerts appear here", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(insights, key = { it.insight_id }) { item ->
            InsightCard(item, { onApprove(item.insight_id) }, { onDismiss(item.insight_id) })
        }
    }
}

@Composable
private fun InsightCard(item: InsightDto, onApprove: () -> Unit, onDismiss: () -> Unit) {
    val badgeColor = when {
        item.is_scam_warning -> DangerRose
        item.is_payment || item.autonomy_level == "L3_gate" -> WarnAmber
        item.urgency == "critical" -> DangerRose
        item.autonomy_level == "L1_auto" -> SafeGreen
        else -> Cyan
    }
    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    when {
                        item.is_scam_warning -> Icons.Rounded.Warning
                        item.event_type == "call_state" -> Icons.Rounded.Call
                        item.is_payment -> Icons.Rounded.Security
                        else -> Icons.Rounded.AutoAwesome
                    },
                    null,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    if (item.is_scam_warning) "SCAM WARNING" else "${item.event_type.uppercase()} · ${item.autonomy_level}",
                    color = badgeColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(item.spoken_brief, fontSize = 15.sp, lineHeight = 21.sp)
            if (item.status == "pending" && !item.is_scam_warning) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Text(
                            when (item.suggested_action.dismiss_action_type) {
                                "reject_call" -> "Decline"
                                "snooze_alarm" -> "Snooze 10m"
                                else -> "Dismiss"
                            }
                        )
                    }
                    Button(
                        onClick = onApprove,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (item.is_payment) WarnAmber else Violet)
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
}

@Composable
private fun ContextScreen(snap: VoiceUiSnapshot, onClearMemory: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        GlassSection(Icons.Rounded.Psychology, "Live Status (SSE)") {
            Text("${snap.statusWord}${if (snap.statusDetail.isNotBlank()) " — ${snap.statusDetail}" else ""}")
        }
        GlassSection(Icons.Rounded.AutoAwesome, "Chat Memory (Last 5)") {
            if (snap.memoryTurns.isEmpty()) {
                Text("No saved conversation turns yet.")
            } else {
                snap.memoryTurns.forEach { turn ->
                    Text(
                        "${if (turn.mine) "You" else "Voice OS"}: ${turn.text}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedButton(onClick = onClearMemory, shape = RoundedCornerShape(14.dp)) {
                    Text("Clear memory")
                }
            }
        }
        GlassSection(Icons.Rounded.BatteryChargingFull, "Battery") {
            Text(if (snap.batteryLevel >= 0) "${snap.batteryLevel}% ${if (snap.batteryCharging) "(Charging)" else ""}" else "Waiting for signal…")
        }
        GlassSection(Icons.Rounded.Wifi, "Network") { Text(snap.networkStatus) }
        GlassSection(Icons.Rounded.Security, "Privacy Shield") {
            Text("PIIGuard ON · Password Masking ON · FLAG_SECURE Gatekeeper ON")
        }
        GlassSection(Icons.Rounded.CalendarMonth, "Upcoming 24h Calendar") {
            if (snap.upcomingCalendar.isEmpty()) Text("No upcoming events synced yet.")
            else snap.upcomingCalendar.forEach { evt ->
                Text("• ${evt.title}${if (evt.location.isNotBlank()) " (${evt.location})" else ""}")
            }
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
    val round = RoundedCornerShape(16.dp)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
        GlassSection(Icons.Rounded.PhoneAndroid, "Phone control") {
            Text("Lets Voice OS read the screen, tap, type, receive notifications, and show the floating bubble.")
            Button({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, Modifier.fillMaxWidth()) { Text("Enable accessibility") }
            Button({ context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, Modifier.fillMaxWidth()) { Text("Allow notification access") }
            Button({ context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }, Modifier.fillMaxWidth()) { Text("Allow AirPods floating bubble") }
            Button({ context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }, Modifier.fillMaxWidth()) { Text("Ignore battery optimization") }
        }

        GlassSection(Icons.Rounded.Link, "Connection & Preferences") {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Server URL") }, shape = round, singleLine = true)
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("API token (optional)") }, shape = round, singleLine = true, visualTransformation = PasswordVisualTransformation())
            OutlinedTextField(lang, { lang = it }, Modifier.fillMaxWidth(), label = { Text("Language (Hinglish / Hindi / Marathi / English)") }, shape = round, singleLine = true)
            OutlinedTextField(emergency, { emergency = it }, Modifier.fillMaxWidth(), label = { Text("Emergency Contact") }, shape = round, singleLine = true)

            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Quiet Hours (11 PM – 7 AM)")
                Switch(checked = quiet, onCheckedChange = { quiet = it })
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Auto Power Saver (≤15% battery)")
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
                        api.savePreferences(
                            mapOf(
                                "language" to lang,
                                "quiet_hours" to if (quiet) "on" else "off",
                                "auto_power_saver" to if (autoSaver) "on" else "off",
                                "emergency_contact" to emergency
                            )
                        )
                    }
                    savedMsg = "Saved & reconnecting…"
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = round
            ) {
                Text("Save connection")
            }
            if (savedMsg.isNotBlank()) Text(savedMsg, color = SafeGreen, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(12.dp))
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
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Security, null, Modifier.size(38.dp), tint = if (isPayment) DangerRose else WarnAmber)
            Text(if (isPayment) "Payment Gateway Guard" else "Confirm Action", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(prompt, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            LinearProgressIndicator(progress = { secondsLeft / 60f }, Modifier.fillMaxWidth())
            Text("Expires in ${secondsLeft}s", style = MaterialTheme.typography.bodySmall)
            Button(onConfirm, Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = if (isPayment) DangerRose else Violet)) { Text("Confirm", color = Color.White) }
            OutlinedButton(onCancel, Modifier.fillMaxWidth().height(52.dp)) { Text("Cancel") }
        }
    }
}
