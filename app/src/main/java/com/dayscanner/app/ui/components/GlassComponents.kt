package com.dayscanner.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.ui.theme.DayColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile spring-press + subtle haptic click modifier for expressive, premium interactions.
 */
fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.955f,
    haptic: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bouncyScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled
        ) {
            if (haptic) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

/**
 * Airy, modern light cyan ambient glass backdrop with gently drifting luminous radial blooms.
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val inf = rememberInfiniteTransition(label = "ambientGlass")
    val drift by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "driftPhase"
    )
    val breath by inf.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        DayColors.CanvasTop,
                        DayColors.CanvasMid,
                        DayColors.CanvasBottom
                    )
                )
            )
            .drawBehind {
                val dx1 = cos(drift) * size.minDimension * 0.045f
                val dy1 = sin(drift) * size.minDimension * 0.035f
                val c1 = Offset(size.width * 0.90f + dx1, size.height * 0.07f + dy1)
                val r1 = size.minDimension * 0.74f * breath
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x4600C2D1), Color.Transparent),
                        center = c1,
                        radius = r1
                    ),
                    radius = r1,
                    center = c1
                )

                val dx2 = sin(drift * 0.8f) * size.minDimension * 0.04f
                val dy2 = cos(drift * 0.8f) * size.minDimension * 0.04f
                val c2 = Offset(size.width * 0.06f + dx2, size.height * 0.36f + dy2)
                val r2 = size.minDimension * 0.64f * (2f - breath * 0.95f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x3238BDF8), Color.Transparent),
                        center = c2,
                        radius = r2
                    ),
                    radius = r2,
                    center = c2
                )

                val dx3 = -cos(drift) * size.minDimension * 0.035f
                val dy3 = sin(drift * 0.6f) * size.minDimension * 0.035f
                val c3 = Offset(size.width * 0.82f + dx3, size.height * 0.89f + dy3)
                val r3 = size.minDimension * 0.70f * breath
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x3022D3EE), Color.Transparent),
                        center = c3,
                        radius = r3
                    ),
                    radius = r3,
                    center = c3
                )
            },
        content = content
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    strong: Boolean = false,
    elevation: Dp = 8.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val bg = if (strong) DayColors.GlassSurfaceStrong else DayColors.GlassSurface
    val rim = if (DayColors.isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color(0x4067E8F9),
                Color(0x18FFFFFF),
                Color(0x2822D3EE)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                DayColors.CyanSoft.copy(alpha = 0.28f),
                Color.White.copy(alpha = 0.68f)
            )
        )
    }
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.bouncyClickable(pressedScale = 0.975f, onClick = onClick) else Modifier)
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color(0x1A007E8F),
                spotColor = Color(0x22007E8F)
            )
            .clip(shape)
            .background(bg)
            .border(BorderStroke(1.dp, rim), shape)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun CyanGradientButton(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val gradient = if (enabled) {
        Brush.horizontalGradient(listOf(DayColors.CyanPrimary, DayColors.CyanBright, Color(0xFF22D3EE)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFFB5CDD4), Color(0xFFC5DAE0)))
    }
    Box(
        modifier = modifier
            .bouncyClickable(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .height(50.dp)
            .shadow(
                elevation = if (enabled) 12.dp else 0.dp,
                shape = shape,
                ambientColor = Color(0x4800899D),
                spotColor = Color(0x6000C2D1)
            )
            .clip(shape)
            .background(gradient)
            .border(1.dp, Color.White.copy(alpha = 0.42f), shape)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        if (selected) DayColors.CyanPrimary else if (DayColors.isDark) Color(0xFF142A36) else Color.White.copy(alpha = 0.78f),
        animationSpec = tween(220),
        label = "chipBg"
    )
    val fg by animateColorAsState(
        if (selected) (if (DayColors.isDark) Color(0xFF04222B) else Color.White) else DayColors.DeepTeal,
        animationSpec = tween(220),
        label = "chipFg"
    )
    val borderColor by animateColorAsState(
        if (selected) DayColors.CyanBright.copy(alpha = 0.75f) else DayColors.GlassHairline,
        animationSpec = tween(220),
        label = "chipBorder"
    )
    val elev by animateDpAsState(
        if (selected) 6.dp else 1.dp,
        animationSpec = tween(220),
        label = "chipElev"
    )
    Surface(
        shape = RoundedCornerShape(50),
        color = bg,
        shadowElevation = elev,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .bouncyClickable(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(50))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
fun QuickActionOrb(
    icon: ImageVector,
    label: String,
    accent: Color = DayColors.CyanPrimary,
    containerColor: Color = Color(0xFFE2F6F9),
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .bouncyClickable(pressedScale = 0.91f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .shadow(
                    elevation = 7.dp,
                    shape = CircleShape,
                    ambientColor = accent.copy(alpha = 0.30f),
                    spotColor = accent.copy(alpha = 0.32f)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (DayColors.isDark) listOf(Color(0xFF193544), Color(0xFF102430))
                        else listOf(Color.White.copy(alpha = 0.92f), containerColor)
                    )
                )
                .border(1.2.dp, if (DayColors.isDark) Color(0x3867E8F9) else Color.White.copy(alpha = 0.95f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(23.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = DayColors.DeepTeal,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = DayColors.DeepTeal,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .bouncyClickable(pressedScale = 0.90f, onClick = onClick)
            .size(42.dp)
            .shadow(5.dp, CircleShape, ambientColor = Color(0x1C007E8F), spotColor = Color(0x1E007E8F))
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    if (DayColors.isDark) listOf(Color(0xFF193444), Color(0xFF10232F))
                    else listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.78f))
                )
            )
            .border(1.dp, if (DayColors.isDark) Color(0x3867E8F9) else Color.White.copy(alpha = 0.98f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun FormatBadge(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.13f))
            .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp,
            maxLines = 1
        )
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
