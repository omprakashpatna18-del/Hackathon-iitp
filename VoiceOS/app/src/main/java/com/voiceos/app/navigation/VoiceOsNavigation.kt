package com.voiceos.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.voiceos.app.ui.VoiceInteractionState
import com.voiceos.app.ui.VoiceOsViewModel
import com.voiceos.app.ui.confirmation.ConfirmationBottomSheet
import com.voiceos.app.ui.home.HomeScreen
import com.voiceos.app.ui.notifications.NotificationsScreen
import com.voiceos.app.ui.security.CredentialVaultViewModel
import com.voiceos.app.ui.security.SecurityScreen
import com.voiceos.app.ui.theme.VoiceBackground
import com.voiceos.app.ui.theme.VoiceSurface
import com.voiceos.app.ui.theme.VoiceSurfaceRaised
import com.voiceos.app.voice.AndroidSpeechOutput

private data class Destination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val destinations = listOf(
    Destination("home", "Home", Icons.Filled.Home),
    Destination("notifications", "Notifications", Icons.Filled.Notifications),
    Destination("security", "Security", Icons.Filled.Security),
)

@Composable
fun VoiceOsNavigation(
    viewModel: VoiceOsViewModel,
    credentialVaultViewModel: CredentialVaultViewModel,
) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val vaultState by credentialVaultViewModel.uiState.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    var showConfirmation by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val currentOnSpeaking by rememberUpdatedState {
        viewModel.setVoiceState(VoiceInteractionState.SPEAKING)
    }
    val currentOnSpeechFinished by rememberUpdatedState {
        viewModel.setVoiceState(VoiceInteractionState.IDLE)
    }
    val speechOutput = remember(context) {
        AndroidSpeechOutput(
            context = context,
            onStarted = { currentOnSpeaking() },
            onFinished = { currentOnSpeechFinished() },
            onLanguageFallback = viewModel::onVoiceNotice,
            onError = viewModel::onVoiceError,
        )
    }
    DisposableEffect(speechOutput) {
        onDispose { speechOutput.destroy() }
    }
    LaunchedEffect(uiState.replySequence) {
        if (uiState.replySequence > 0) {
            val spokenText = uiState.reply?.spokenText.orEmpty()
            if (spokenText.isBlank()) {
                viewModel.setVoiceState(VoiceInteractionState.IDLE)
            } else {
                speechOutput.speak(spokenText, uiState.speechLanguage)
            }
        }
    }
    LaunchedEffect(uiState.pendingConfirmation, uiState.replySequence) {
        if (uiState.pendingConfirmation) {
            showConfirmation = true
        } else {
            showConfirmation = false
        }
    }

    Box {
        Scaffold(
            containerColor = VoiceBackground,
            bottomBar = {
                NavigationBar(containerColor = VoiceSurface) {
                    destinations.forEach { destination ->
                        val selected = currentDestination
                            ?.hierarchy
                            ?.any { it.route == destination.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label,
                                )
                            },
                            label = { Text(destination.label) },
                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                selectedIconColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                selectedTextColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                indicatorColor = VoiceSurfaceRaised,
                            ),
                        )
                    }
                }
            },
        ) { contentPadding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(contentPadding),
            ) {
                composable("home") {
                    HomeScreen(
                        state = uiState,
                        onDraftChange = viewModel::updateDraftCommand,
                        onRefresh = viewModel::refreshHealth,
                        onSendCommand = viewModel::sendCommand,
                        onSendRecognizedCommand = viewModel::sendRecognizedCommand,
                        onVoiceStateChanged = viewModel::setVoiceState,
                        onVoiceError = viewModel::onVoiceError,
                        onLanguageChange = viewModel::setSpeechLanguage,
                        onOpenConfirmation = { showConfirmation = true },
                    )
                }
                composable("notifications") {
                    NotificationsScreen(
                        state = uiState,
                        onReconnect = viewModel::connectNotifications,
                        onReplyByVoice = { appName ->
                            viewModel.requestVoiceReply(appName)
                            navController.navigate("home") {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable("security") {
                    SecurityScreen(
                        state = uiState,
                        vaultState = vaultState,
                        vaultViewModel = credentialVaultViewModel,
                        onReconnectNotifications = viewModel::connectNotifications,
                    )
                }
            }
        }

        if (showConfirmation && uiState.pendingConfirmation) {
            ConfirmationBottomSheet(
                state = uiState,
                onConfirm = viewModel::confirmAction,
                onCancel = viewModel::cancelAction,
                onDismiss = { showConfirmation = false },
            )
        }
    }
}
