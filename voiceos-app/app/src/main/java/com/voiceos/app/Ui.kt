package com.voiceos.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Violet = Color(0xFF7C5CFF)
val Cyan = Color(0xFF22D3EE)
val Pink = Color(0xFFFF6FB5)
val Accent = Brush.linearGradient(listOf(Violet, Color(0xFF22A7EE)))

/**
 * The card surface: a soft top-lit fill with a hairline edge. No elevation shadow,
 * which keeps scrolling cheap. [solid] is for bars that float over content.
 */
@Composable
fun Glass(modifier: Modifier = Modifier, radius: Dp = 22.dp, solid: Boolean = false, content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.red < 0.5f
    val fill = remember(dark, solid) {
        Brush.verticalGradient(
            if (dark) {
                if (solid) listOf(Color(0xFF222240), Color(0xFF19192F))
                else listOf(Color(0xE6202039), Color(0xD9171729))
            } else listOf(Color.White, Color.White.copy(alpha = if (solid) 1f else 0.86f))
        )
    }
    val edge = remember(dark) {
        Brush.verticalGradient(
            if (dark) listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f))
            else listOf(Violet.copy(alpha = 0.14f), Violet.copy(alpha = 0.07f))
        )
    }
    val shape = RoundedCornerShape(radius)
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.background(fill).border(1.dp, edge, shape), propagateMinConstraints = true) { content() }
    }
}

/** A clickable that shrinks very slightly while held. */
@Composable
fun Modifier.pressable(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.97f else 1f, spring(stiffness = 900f), label = "press")
    // Read inside graphicsLayer, so the animation redraws without recomposing.
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(source, LocalIndication.current, onClick = onClick)
}

/** An icon in a softly tinted rounded square. */
@Composable
fun Badge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(42.dp).background(tint.copy(alpha = 0.15f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
    }
}

@Composable
fun Section(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(icon)
                Text(title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB4A2FF), onPrimary = Color(0xFF1C0F5C),
    primaryContainer = Color(0xFF35286E), onPrimaryContainer = Color(0xFFE6DEFF),
    secondaryContainer = Color(0xFF2D2854), onSecondaryContainer = Color(0xFFE6DEFF),
    background = Color(0xFF0B0B1A), surface = Color(0xFF17172B),
    surfaceVariant = Color(0xFF26263F), onSurfaceVariant = Color(0xFFB9B7CF),
    outlineVariant = Color(0xFF34344F),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B3FE0),
    primaryContainer = Color(0xFFE6DEFF), onPrimaryContainer = Color(0xFF1C0F5C),
    secondaryContainer = Color(0xFFE9E4FF), onSecondaryContainer = Color(0xFF1C0F5C),
    background = Color(0xFFF2F1FF), surface = Color.White,
    surfaceVariant = Color(0xFFEBE9F8), onSurfaceVariant = Color(0xFF55536B),
    outlineVariant = Color(0xFFDDDAF0),
)

private val AppType = Typography(
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun VoiceTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = AppType, content = content)
}

/** The opaque background with its colour glows. The gradients are built once per size, not per frame. */
fun Modifier.backdrop(base: Color) = background(base).drawWithCache {
    val r = (size.width * 0.8f).coerceAtLeast(1f)
    val glows = listOf(
        Triple(Violet, 0f, 0.15f), Triple(Cyan, 1f, 0.55f), Triple(Pink, 0.15f, 0.95f),
    ).map { (color, x, y) ->
        val center = Offset(size.width * x, size.height * y)
        center to Brush.radialGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent), center, r)
    }
    onDrawBehind { glows.forEach { (center, brush) -> drawCircle(brush, r, center) } }
}
