package com.voiceos.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.voiceos.app.ui.VoiceOsViewModel
import com.voiceos.app.ui.confirmation.ConfirmationScreen
import com.voiceos.app.ui.home.HomeScreen
import com.voiceos.app.ui.notifications.NotificationsScreen
import com.voiceos.app.ui.security.SecurityScreen

private data class Destination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val destinations = listOf(
    Destination("home", "Home", Icons.Filled.Home),
    Destination("confirmation", "Confirm", Icons.Filled.CheckCircle),
    Destination("notifications", "Alerts", Icons.Filled.Notifications),
    Destination("security", "Security", Icons.Filled.Security),
)

@Composable
fun VoiceOsNavigation(viewModel: VoiceOsViewModel) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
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
                    onRefresh = viewModel::refreshHealth,
                    onSendCommand = viewModel::sendCommand,
                    onError = viewModel::showError,
                    onOpenConfirmation = {
                        navController.navigate("confirmation")
                    },
                )
            }
            composable("confirmation") {
                ConfirmationScreen(
                    state = uiState,
                    onRefresh = viewModel::refreshHealth,
                    onConfirm = viewModel::confirmAction,
                    onCancel = viewModel::cancelAction,
                )
            }
            composable("notifications") {
                NotificationsScreen()
            }
            composable("security") {
                SecurityScreen()
            }
        }
    }
}
