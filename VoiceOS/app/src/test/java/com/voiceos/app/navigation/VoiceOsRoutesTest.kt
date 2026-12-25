package com.voiceos.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceOsRoutesTest {
    @Test
    fun navigationTabsUseUniqueRoutesAndTheExpectedScreens() {
        val routes = VoiceOsRoutes.bottomTabs.map(VoiceOsTabRoute::route)

        assertEquals(3, routes.distinct().size)
        assertEquals(
            listOf(VoiceOsRoutes.HOME, VoiceOsRoutes.NOTIFICATIONS, VoiceOsRoutes.SECURITY),
            routes,
        )
        assertTrue(VoiceOsRoutes.bottomTabs.all { it.label.isNotBlank() })
    }
}
