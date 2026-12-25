package com.voiceos.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voiceos.app.data.TaskPlanDto
import kotlinx.coroutines.delay

private val AgSurface = Color(0xFF141416)
private val AgBorder = Color(0x1AFFFFFF)
private val AgDoneInk = Color(0xFF71717A)
private val AgActiveInk = Color(0xFFF4F4F5)
private val AgPendingInk = Color(0xFFD4D4D8)
private val AgPendingRing = Color(0xFF52525B)
private val AgWarnAmber = Color(0xFFF59E0B)
private val AgFailRose = Color(0xFFFB7185)
private val AgFooterInk = Color(0xFF8A8A93)

/**
 * Minimal Antigravity-style live task checklist card:
 * - Done: outlined circle-check + muted text (no heavy strikethrough)
 * - In progress: animated 2x2 pulsing dot grid + bright white text
 * - Pending: thin hollow circle + clean light-gray text
 * - Subtle status footer below the card ("Opening Amazon · 12s >")
 */
@Composable
fun AntigravityPlannerCard(
    plan: TaskPlanDto,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isSuccess = plan.overall == "success"
    val activeStep = plan.steps.firstOrNull { it.status == "in_progress" }
    val doneCount = plan.steps.count { it.status == "done" }
    val total = plan.steps.size

    var elapsedSeconds by remember(plan.task_id) { mutableIntStateOf(0) }
    LaunchedEffect(plan.task_id, isSuccess) {
        while (!isSuccess) {
            delay(1000L)
            elapsedSeconds++
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = AgSurface,
            border = BorderStroke(1.dp, AgBorder)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                plan.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (step.status) {
                            "done" -> Icon(
                                imageVector = Icons.Rounded.CheckCircleOutline,
                                contentDescription = "Done",
                                tint = AgDoneInk,
                                modifier = Modifier.size(18.dp)
                            )
                            "in_progress" -> PulsingDotGrid(
                                modifier = Modifier.size(18.dp),
                                color = AgActiveInk
                            )
                            "paused" -> Icon(
                                imageVector = Icons.Rounded.PauseCircleOutline,
                                contentDescription = "Paused",
                                tint = AgWarnAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            "failed" -> Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Failed",
                                tint = AgFailRose,
                                modifier = Modifier.size(18.dp)
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = "Pending",
                                tint = AgPendingRing,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 19.sp
                            ),
                            fontWeight = if (step.status == "in_progress") FontWeight.Medium else FontWeight.Normal,
                            color = when (step.status) {
                                "done" -> AgDoneInk
                                "in_progress" -> AgActiveInk
                                "paused" -> AgWarnAmber
                                "failed" -> AgFailRose
                                else -> AgPendingInk
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Subtle Antigravity footer line below the card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = isSuccess) { onDismiss() }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val footerText = when {
                isSuccess -> "Done · $doneCount/$total steps · ${elapsedSeconds}s · tap to dismiss"
                plan.overall == "awaiting_confirmation" -> "Waiting for your confirmation · ${elapsedSeconds}s"
                activeStep != null -> "${activeStep.title}  ${elapsedSeconds}s"
                else -> "Planning · ${elapsedSeconds}s"
            }
            Text(
                text = footerText,
                color = AgFooterInk,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AgFooterInk,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

/**
 * Animated 2x2 pulsing dot indicator matching the Antigravity active-step icon.
 */
@Composable
private fun PulsingDotGrid(
    modifier: Modifier = Modifier,
    color: Color = AgActiveInk
) {
    val transition = rememberInfiniteTransition(label = "dot_grid")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )
    Canvas(modifier = modifier) {
        val radius = size.minDimension * 0.135f
        val left = size.width * 0.31f
        val right = size.width * 0.69f
        val top = size.height * 0.31f
        val bottom = size.height * 0.69f
        val positions = listOf(
            Offset(left, top),
            Offset(right, top),
            Offset(right, bottom),
            Offset(left, bottom)
        )
        positions.forEachIndexed { idx, offset ->
            val dist = kotlin.math.abs(phase - idx)
            val wrappedDist = minOf(dist, 4f - dist)
            val alpha = (1f - (wrappedDist * 0.48f)).coerceIn(0.28f, 1f)
            drawCircle(color = color.copy(alpha = alpha), radius = radius, center = offset)
        }
    }
}
