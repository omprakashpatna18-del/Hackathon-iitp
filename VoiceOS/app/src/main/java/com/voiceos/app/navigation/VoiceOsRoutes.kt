package com.voiceos.app.navigation

data class VoiceOsTabRoute(
    val route: String,
    val label: String,
)

object VoiceOsRoutes {
    const val HOME = "home"
    const val NOTIFICATIONS = "notifications"
    const val SECURITY = "security"

    val bottomTabs = listOf(
        VoiceOsTabRoute(HOME, "Home"),
        VoiceOsTabRoute(NOTIFICATIONS, "Notifications"),
        VoiceOsTabRoute(SECURITY, "Security"),
    )
}
