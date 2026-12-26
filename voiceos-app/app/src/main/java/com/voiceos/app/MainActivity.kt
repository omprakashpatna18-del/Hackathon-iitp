package com.voiceos.app

import android.graphics.Color as AColor
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {

    override fun onStart() {
        super.onStart()
        // Start the microphone foreground bridge only after the user has granted
        // microphone access. No sensitive permissions are requested automatically.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            com.voiceos.app.service.VoiceOsForegroundService.start(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: MainViewModel = viewModel()
            // Only when the theme changes, not on every recomposition.
            LaunchedEffect(vm.dark) {
                val bars = if (vm.dark) SystemBarStyle.dark(AColor.TRANSPARENT)
                else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            VoiceTheme(vm.dark) { App(vm) }
        }
    }
}

@Composable
fun App(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val screens = rememberSaveableStateHolder()
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().backdrop(background)) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = { TopBar(vm) },
            bottomBar = {
                if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) NavBar(vm, tab) { tab = it }
            },
        ) { padding ->
            AnimatedContent(
                targetState = tab,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize(),
                transitionSpec = {
                    val side = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(180)) + slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { side * it / 14 }) togetherWith
                        fadeOut(tween(90))
                },
                label = "tab",
            ) { current ->
                // Keeps each tab's scroll position and typed text while you are elsewhere.
                screens.SaveableStateProvider(current) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                        when (current) {
                            0 -> Home(vm)
                            1 -> Insights(vm)
                            2 -> PhoneContext(vm)
                            else -> Vault(vm)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(vm: MainViewModel) {
    val context = LocalContext.current
    val greeting = remember {
        when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning · ready to help"
            in 12..16 -> "Good afternoon · ready to help"
            else -> "Good evening · ready to help"
        }
    }
    Row(Modifier.statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("TrioAgent", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            Text(greeting, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Glass(radius = 50.dp) {
            IconButton({ minimize(context as ComponentActivity) }) {
                Icon(Icons.Rounded.PictureInPictureAlt, "Minimize to bubble")
            }
        }
        Spacer(Modifier.width(8.dp))
        Glass(radius = 50.dp) {
            IconButton({ vm.toggleTheme() }) {
                Crossfade(vm.dark, label = "theme") {
                    Icon(if (it) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, "Switch theme")
                }
            }
        }
    }
}

private val Tabs = listOf(
    Icons.Rounded.Mic to "Voice",
    Icons.Rounded.AutoAwesome to "Insights",
    Icons.Rounded.Sensors to "Context",
    Icons.Rounded.Settings to "Settings",
)

@Composable
private fun NavBar(vm: MainViewModel, tab: Int, select: (Int) -> Unit) {
    Glass(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), 30.dp, solid = true) {
        Row(Modifier.fillMaxWidth().padding(6.dp).selectableGroup()) {
            Tabs.forEachIndexed { i, (icon, name) ->
                val picked = tab == i
                val pill by animateColorAsState(
                    if (picked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, tween(200), label = "pill")
                val ink by animateColorAsState(
                    if (picked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    tween(200), label = "ink")
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(pill)
                        .selectable(picked, role = Role.Tab) { select(i) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BadgedBox(badge = {
                        if (i == 1 && vm.insights.isNotEmpty()) androidx.compose.material3.Badge { Text("${vm.insights.size}") }
                    }) { Icon(icon, null, tint = ink) }
                    Text(name, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Chip(icon: ImageVector, text: String, vm: MainViewModel) {
    Glass(radius = 18.dp) {
        Row(Modifier.pressable { vm.send(text) }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun Vault(vm: MainViewModel) {
    // Held above the list so scrolling does not clear them. Not saveable: a secret must not reach saved state.
    var label by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val round = RoundedCornerShape(16.dp)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        item(key = "setup") { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { DeviceSetup(vm) } }
        item(key = "prefs") { Preferences(vm) }
        item(key = "connection") {
            Section(Icons.Rounded.Link, "Connection") {
                OutlinedTextField(vm.url, { vm.url = it }, Modifier.fillMaxWidth(), label = { Text("Server URL") }, singleLine = true, shape = round, leadingIcon = { Icon(Icons.Rounded.Dns, null) })
                OutlinedTextField(vm.token, { vm.token = it }, Modifier.fillMaxWidth(), label = { Text("API token (optional)") }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Key, null) },
                    shape = round, visualTransformation = PasswordVisualTransformation())
                Button({ vm.saveConnection() }, Modifier.fillMaxWidth().height(50.dp), shape = round) { Text("Save connection") }
            }
        }
        item(key = "vault") {
            Section(Icons.Rounded.Lock, "Credential vault") {
                Text("Stored encrypted on this phone.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("App label") }, singleLine = true, shape = round)
                OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), label = { Text("Secret") }, singleLine = true,
                    shape = round, visualTransformation = PasswordVisualTransformation())
                Button({ vm.saveSecret(label.trim(), secret); label = ""; secret = "" }, shape = round,
                    enabled = label.isNotBlank() && secret.isNotEmpty()) { Text("Save") }
                vm.vaultLabels.forEach {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it, Modifier.weight(1f))
                        IconButton({ vm.deleteSecret(it) }) { Icon(Icons.Rounded.Delete, "Delete $it") }
                    }
                }
            }
        }
    }
}
