package com.voiceos.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voiceos.app.ui.VoiceInteractionState
import com.voiceos.app.ui.theme.VoiceAccent
import com.voiceos.app.ui.theme.VoiceBackground
import com.voiceos.app.ui.theme.VoiceBlue
import com.voiceos.app.ui.theme.VoiceCyan
import com.voiceos.app.ui.theme.VoiceMuted
import com.voiceos.app.ui.theme.VoiceOutline
import com.voiceos.app.ui.theme.VoiceSurface
import com.voiceos.app.ui.theme.VoiceSurfaceRaised
import com.voiceos.app.ui.theme.VoiceText

@Composable
fun VoiceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, VoiceOutline.copy(alpha = 0.72f), RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        color = VoiceSurface,
        content = content,
    )
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(VoiceSurfaceRaised)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Text(
            text = label,
            color = VoiceText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun VoiceOrb(
    voiceState: VoiceInteractionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = when (voiceState) {
        VoiceInteractionState.IDLE -> VoiceAccent
        VoiceInteractionState.LISTENING -> VoiceCyan
        VoiceInteractionState.THINKING -> VoiceBlue
        VoiceInteractionState.SPEAKING -> VoiceAccent
    }
    val targetScale = when (voiceState) {
        VoiceInteractionState.IDLE -> 1f
        VoiceInteractionState.LISTENING -> 1.07f
        VoiceInteractionState.THINKING -> 0.96f
        VoiceInteractionState.SPEAKING -> 1.04f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(stiffness = 180f),
        label = "voice-orb-scale",
    )
    val transition = rememberInfiniteTransition(label = "voice-orb-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.98f,
        targetValue = if (voiceState == VoiceInteractionState.IDLE) 1.015f else 1.045f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (voiceState == VoiceInteractionState.THINKING) 900 else 1500,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "voice-orb-pulse-scale",
    )
    val stateLabel = voiceState.name.lowercase().replaceFirstChar(Char::uppercase)

    Box(
        modifier = modifier
            .size(224.dp)
            .graphicsLayer {
                scaleX = scale * pulse
                scaleY = scale * pulse
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.32f),
                        accent.copy(alpha = 0.1f),
                        VoiceBackground,
                    ),
                ),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$stateLabel. Tap to speak." },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.25f),
                            VoiceSurfaceRaised,
                            VoiceSurface,
                        ),
                    ),
                )
                .border(1.dp, accent.copy(alpha = 0.48f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(42.dp),
            )
        }
    }
}

@Composable
fun SectionHeading(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                subtitle,
                color = VoiceMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun SecurityStatusRow(
    title: String,
    status: String,
    detail: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(8.dp)
                .background(color, CircleShape),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    status,
                    color = color,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                detail,
                color = VoiceMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
