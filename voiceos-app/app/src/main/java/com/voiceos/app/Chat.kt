package com.voiceos.app

import android.Manifest
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*

@Composable
/** onMic is set only by the floating window, which gets the compact layout. */
fun Home(vm: MainViewModel, onMic: (() -> Unit)? = null) {
    val compact = onMic != null
    val context = LocalContext.current
    val speak: () -> Unit = onMic ?: run {
        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) {
                com.voiceos.app.service.VoiceOsForegroundService.start(context)
                vm.listen()
            }
        }
        val ask: () -> Unit = { mic.launch(Manifest.permission.RECORD_AUDIO) }
        ask
    }
    val thinking = vm.orb == Orb.THINKING
    val appSnap by com.voiceos.app.data.AppState.snapshot.collectAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val list = rememberLazyListState()
    LaunchedEffect(vm.messages.size, thinking, appSnap.activePlan) {
        val count = vm.messages.size + if (thinking) 1 else 0
        if (count > 0) list.animateScrollToItem(count - 1)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        appSnap.activePlan?.let { plan ->
            com.voiceos.app.ui.AntigravityPlannerCard(
                plan = plan,
                onDismiss = { com.voiceos.app.data.AppState.update { it.copy(activePlan = null) } },
                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
            )
        }
        val h = vm.health
        val online = h != null && (h.remote_connected || h.adb_connected)
        if (vm.messages.isEmpty() && compact) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("How can I help?") }
        } else if (vm.messages.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
                Box(Modifier.size(132.dp).background(Violet.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(104.dp).clip(CircleShape)
                        .pressable {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            speak()
                        }
                        .background(Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Mic, "Start voice input", Modifier.size(44.dp), tint = Color.White)
                    }
                }
                Text("How can I help?", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("Speak naturally or type a request.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = speak, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Rounded.Mic, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start talking")
                }
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), list,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(vm.messages, key = { it.id }) { Box(Modifier.animateItem()) { Bubble(it) { approve -> vm.confirmPending(it.id, approve) } } }
            if (thinking) item { Thinking() }
        }
        if (vm.messages.isEmpty() && !compact) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Try asking",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Chip(Icons.Rounded.BatteryChargingFull, "Battery check karo", vm)
                    Chip(Icons.Rounded.Event, "Aaj ka schedule batao", vm)
                    Chip(Icons.Rounded.NotificationsOff, "Office group mute karo", vm)
                    Chip(Icons.AutoMirrored.Rounded.Chat, "Mummy ko message bhejo", vm)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Composer(vm, thinking, speak)
    }
}

/** Its own function, so typing redraws only the input bar and not the whole chat. */
@Composable
private fun Composer(vm: MainViewModel, thinking: Boolean, speak: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    Glass(Modifier.fillMaxWidth().padding(bottom = 4.dp), 30.dp, solid = true) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text(if (vm.orb == Orb.LISTENING) "Listening…" else if (thinking) "Interrupt or ask new task…" else "Message Voice OS") },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            if (thinking && typed.isBlank()) {
                FilledIconButton(
                    onClick = { vm.stopTask() },
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Icon(Icons.Rounded.Stop, "Stop task", tint = Color.White)
                }
                Spacer(Modifier.width(6.dp))
            }
            FilledIconButton({ if (typed.isBlank()) speak() else { vm.send(typed); typed = "" } },
                Modifier.size(48.dp)) {
                val icon = if (typed.isNotBlank()) Icons.AutoMirrored.Rounded.Send
                    else if (vm.orb == Orb.LISTENING) Icons.Rounded.GraphicEq else Icons.Rounded.Mic
                Crossfade(icon, animationSpec = tween(140), label = "send") {
                    Icon(it, if (typed.isBlank()) "Speak" else "Send")
                }
            }
        }
    }
}

@Composable
fun Bubble(msg: Msg, onConfirmation: (Boolean) -> Unit = {}) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (msg.mine) Alignment.End else Alignment.Start) {
        if (msg.mine) {
            Text(msg.text, Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp))
                .background(Accent).padding(16.dp, 11.dp), color = Color.White)
        } else {
            Text("Voice OS", Modifier.padding(start = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Glass(Modifier.widthIn(max = 340.dp).fillMaxWidth(), 20.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (msg.requiresConfirmation) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (msg.isPayment) Icons.Rounded.Security else Icons.Rounded.TaskAlt, null,
                                tint = if (msg.isPayment) Color(0xFFFFB86B) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp))
                            Text(if (msg.isPayment) "Security confirmation" else "Action confirmation",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        }
                    }
                    Text(msg.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (msg.requiresConfirmation) {
                        when {
                            msg.confirmationResolved != null -> {
                                val resolvedColor = when (msg.confirmationResolved?.lowercase()) {
                                    "confirmed" -> Color(0xFF22C55E)
                                    "cancelled" -> Color(0xFFEF4444)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                val resolvedIcon = if (msg.confirmationResolved.equals("Cancelled", ignoreCase = true))
                                    Icons.Rounded.Cancel else Icons.Rounded.CheckCircle
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(resolvedIcon, null, tint = resolvedColor, modifier = Modifier.size(18.dp))
                                    Text("  ${msg.confirmationResolved}", style = MaterialTheme.typography.labelLarge,
                                        color = resolvedColor)
                                }
                            }
                            msg.confirmationBusy -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("  ${if (msg.isPayment) "Processing securely…" else "Processing…"}",
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { onConfirmation(false) }, modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFDC2626), contentColor = Color.White)) {
                                    Text("Cancel", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                }
                                Button(onClick = { onConfirmation(true) }, modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF16A34A), contentColor = Color.White)) {
                                    Text("Confirm", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A brain inside a spinning ring. */
@Composable
fun Thinking() {
    Glass(radius = 28.dp) {
        Row(Modifier.padding(10.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 2.dp)
                Icon(Icons.Rounded.Psychology, null, Modifier.size(22.dp))
            }
            Text("  Voice OS is thinking…  ")
        }
    }
}
