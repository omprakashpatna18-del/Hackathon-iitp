package com.voiceos.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voiceos.app.ui.TasksDashboardCard
import kotlinx.serialization.json.*

fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
fun JsonObject.flag(key: String) = str(key) == "true"

@Composable
fun Insights(vm: MainViewModel) {
    LaunchedEffect(Unit) { vm.loadInsights() }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        item { Header("Insights", "Things that may need you") { vm.loadInsights() } }
        if (vm.insights.isEmpty()) item {
            Glass(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Badge(Icons.Rounded.TaskAlt, Color(0xFF22C55E))
                    Text("You're all caught up.", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        items(vm.insights, key = { it.str("insight_id") }) { i ->
            val scam = i.flag("is_scam_warning")
            val gated = i.flag("is_payment") || i.str("autonomy_level") == "L3_gate"
            val color = if (scam) Color(0xFFF43F5E) else if (gated) Color(0xFFF59E0B) else Color(0xFF3B82F6)
            Glass(Modifier.animateItem().fillMaxWidth()) {
                Column(
                    Modifier.background(Brush.verticalGradient(listOf(color.copy(alpha = 0.13f), Color.Transparent))).padding(18.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Badge(if (scam) Icons.Rounded.Warning else if (gated) Icons.Rounded.VerifiedUser else Icons.Rounded.AutoAwesome, color)
                        Text(if (scam) "Suspicious message" else if (gated) "Needs your confirmation" else "Suggestion",
                            Modifier.padding(start = 12.dp), color = color, style = MaterialTheme.typography.titleSmall)
                    }
                    if (scam) Text("Do not share any OTP or PIN.", color = color, fontWeight = FontWeight.SemiBold)
                    Text(i.str("spoken_brief"), style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Scam warnings never get an approve button.
                        if (!scam && i["suggested_action"] is JsonObject)
                            Button({
                                if (gated) { vm.askApproval = i } else { vm.act(i.str("insight_id"), true) }
                                Unit
                            }, Modifier.weight(1f)) { Text("Approve") }
                        OutlinedButton({ vm.act(i.str("insight_id"), false) }, Modifier.weight(1f)) { Text("Dismiss") }
                    }
                }
            }
        }
    }
    vm.askApproval?.let { i ->
        AlertDialog(
            onDismissRequest = { vm.askApproval = null },
            icon = { Icon(Icons.Rounded.Warning, null) },
            title = { Text("Confirm this action?") },
            text = { Text(i.str("spoken_brief") + "\n\nPINs and biometrics must be entered by you.") },
            confirmButton = { Button({ vm.act(i.str("insight_id"), true); vm.askApproval = null }) { Text("Confirm") } },
            dismissButton = { TextButton({ vm.askApproval = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun Header(title: String, subtitle: String, refresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(refresh) { Icon(Icons.Rounded.Refresh, "Refresh") }
    }
}

@Composable
fun PhoneContext(vm: MainViewModel) {
    LaunchedEffect(Unit) {
        vm.loadContext()
        vm.loadTasks()
    }
    val appSnap by com.voiceos.app.data.AppState.snapshot.collectAsState()
    val snapshot = vm.snapshot
    val sections = remember {
        listOf(
            Triple("device_state", "Device overview", Icons.Rounded.PhoneAndroid),
            Triple("upcoming_calendar", "Upcoming events", Icons.Rounded.Event),
            Triple("recent_events", "Recent activity", Icons.Rounded.History),
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Your phone", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("A useful snapshot of what Voice OS can see.", style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Security, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                    Text("  Shared device information", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.loadContext(force = true); vm.loadTasks() }) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("Refresh")
                    }
                }
            }
        }
        item(key = "tasks_dashboard") {
            TasksDashboardCard(vm = vm, activePlan = appSnap.activePlan)
        }
        if (snapshot == null) {
            item {
                Glass(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (vm.contextLoading || !vm.contextAttempted) {
                            CircularProgressIndicator()
                            Text("Loading phone context…", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold)
                            Text("Connecting to your phone data.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            Text("Phone context is unavailable", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(vm.contextError ?: "Check that your Voice OS connection is active, then try again.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(onClick = { vm.loadContext(force = true) }) { Text("Try again") }
                        }
                    }
                }
            }
        } else {
            if (vm.contextLoading) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("  Updating phone context…", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (vm.contextError != null) {
                item {
                    Text("Showing the last saved snapshot. Refresh failed: ${vm.contextError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            items(sections, key = { it.first }) { (key, title, icon) ->
                val value = snapshot[key]
                var expanded by rememberSaveable(key) { mutableStateOf(false) }
                val total = when (value) { is JsonObject -> value.size; is JsonArray -> value.size; else -> 0 }
                val limit = if (value is JsonArray) 3 else 6
                Glass(Modifier.fillMaxWidth()) {
                    Column(Modifier.animateContentSize(tween(220)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Badge(icon)
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(when (key) { "device_state" -> "Live device details"; "upcoming_calendar" -> "What is coming up"; else -> "Latest phone activity" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (value == null || value is JsonNull || (value is JsonArray && value.isEmpty()) || (value is JsonObject && value.isEmpty())) {
                            Text("Nothing to show right now.", style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            // Long sections start short so the screen opens quickly. Nothing is dropped.
                            val shown = remember(value, expanded) {
                                when {
                                    expanded -> value
                                    value is JsonObject -> JsonObject(value.entries.take(limit).associate { it.key to it.value })
                                    value is JsonArray -> JsonArray(value.take(limit))
                                    else -> value
                                }
                            }
                            ContextValue(shown)
                            if (total > limit) TextButton({ expanded = !expanded }, Modifier.align(Alignment.CenterHorizontally)) {
                                Text(if (expanded) "Show less" else "Show all $total")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextValue(value: JsonElement, field: String? = null, depth: Int = 0) {
    when (value) {
        is JsonObject -> {
            // Render every field supplied by the phone-context API. Do not silently
            // truncate fields or hide metadata/IDs; users may need the full context.
            val entries = value.entries.toList()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { (key, child) ->
                    if (child is JsonPrimitive) {
                        val raw = child.contentOrNull.orEmpty()
                        val isDate = key.contains("time", true) || key.contains("date", true) ||
                            key.contains("timestamp", true) || key.endsWith("_ts", true) || key.endsWith("Ts", true)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                contextLabel(key),
                                modifier = Modifier.weight(0.42f).padding(end = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                if (isDate) friendlyDate(raw) else friendlyValue(raw),
                                modifier = Modifier.weight(0.58f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                contextLabel(key),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            ContextValue(child, key, depth + 1)
                        }
                    }
                }
            }
        }
        is JsonArray -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                value.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    if (item is JsonObject) {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ContextValue(item, field, depth + 1)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Rounded.Circle, null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(top = 7.dp, end = 10.dp).size(7.dp)
                            )
                            Box(Modifier.weight(1f)) { ContextValue(item, field, depth + 1) }
                        }
                    }
                }
            }
        }
        is JsonPrimitive -> {
            val raw = value.contentOrNull.orEmpty()
            val isDate = field?.contains("time", true) == true ||
                field?.contains("date", true) == true ||
                field?.contains("timestamp", true) == true ||
                field?.endsWith("_ts", true) == true ||
                field?.endsWith("Ts", true) == true
            Text(
                if (isDate) friendlyDate(raw) else friendlyValue(raw),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        else -> Text("Not available", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun contextLabel(raw: String): String = raw
    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
    .replace('_', ' ').replace('-', ' ')
    .trim().split(Regex("\\s+")).joinToString(" ") { word ->
        when (word.lowercase()) {
            "id" -> "ID"
            "wifi" -> "Wi-Fi"
            "cpu" -> "CPU"
            "gps" -> "GPS"
            else -> word.replaceFirstChar { it.uppercase() }
        }
    }

private fun friendlyValue(raw: String): String = when (raw.lowercase()) {
    "true" -> "Yes"
    "false" -> "No"
    "null", "" -> "Not available"
    "connected" -> "Connected"
    "disconnected" -> "Disconnected"
    "charging" -> "Charging"
    "not_charging" -> "Not charging"
    else -> raw.replace('_', ' ').replace('-', ' ').replaceFirstChar { it.uppercase() }
}

private val dateFormat by lazy {
    java.text.SimpleDateFormat("EEE, d MMM yyyy · h:mm a", java.util.Locale.getDefault())
}

private fun friendlyDate(raw: String): String {
    val numeric = raw.toDoubleOrNull()
    val millis = numeric?.let { if (it < 10_000_000_000.0) (it * 1000.0).toLong() else it.toLong() }
    return runCatching {
        dateFormat.format(java.util.Date(millis ?: java.time.Instant.parse(raw).toEpochMilli()))
    }.getOrDefault(raw)
}

@Composable
fun Preferences(vm: MainViewModel) {
    var language by rememberSaveable { mutableStateOf("Hinglish") }
    var quiet by rememberSaveable { mutableStateOf(false) }
    var saver by rememberSaveable { mutableStateOf(false) }
    val aliases = listOf("home", "office", "mom").associateWith { name ->
        key(name) { rememberSaveable { mutableStateOf("") } }
    }
    Section(Icons.Rounded.Tune, "Agent preferences") {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Hinglish", "Hindi", "Marathi", "Tamil", "English").forEach {
                FilterChip(language == it, { language = it }, { Text(it) })
            }
        }
        Toggle(Icons.Rounded.Bedtime, "Quiet hours", "11 PM to 7 AM", quiet) { quiet = it }
        Toggle(Icons.Rounded.BatterySaver, "Auto power saver", "At 15% battery", saver) { saver = it }
        aliases.forEach { (key, text) ->
            OutlinedTextField(text.value, { text.value = it }, Modifier.fillMaxWidth(),
                label = { Text(key.replaceFirstChar { it.uppercase() }) }, singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                leadingIcon = { Icon(when (key) {
                    "home" -> Icons.Rounded.Home
                    "office" -> Icons.Rounded.Business
                    else -> Icons.Rounded.Person
                }, null) })
        }
        Button({
            vm.savePreferences(mapOf("language" to language, "quiet_hours" to if (quiet) "on" else "off",
                "auto_power_saver" to if (saver) "on" else "off") + aliases.mapValues { it.value.value }.filterValues { it.isNotBlank() })
        }, Modifier.fillMaxWidth().height(50.dp)) { Text("Save preferences") }
        Text(vm.prefsStatus, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Toggle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String,
    value: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge(icon)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.bodySmall)
        }
        Switch(value, change)
    }
}
