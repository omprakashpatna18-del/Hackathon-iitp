package com.voiceos.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val VoiceColorScheme = darkColorScheme(
    primary = VoiceAccent,
    onPrimary = VoiceBackground,
    secondary = VoiceCyan,
    onSecondary = VoiceBackground,
    tertiary = VoiceBlue,
    background = VoiceBackground,
    onBackground = VoiceText,
    surface = VoiceSurface,
    onSurface = VoiceText,
    surfaceVariant = VoiceSurfaceRaised,
    onSurfaceVariant = VoiceMuted,
    outline = VoiceOutline,
    error = VoiceDanger,
)

@Composable
fun VoiceOSTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VoiceColorScheme,
        typography = VoiceTypography,
        content = content,
    )
}
