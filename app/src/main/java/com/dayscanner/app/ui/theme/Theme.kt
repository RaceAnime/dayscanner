package com.dayscanner.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DayColors {
    val CyanPrimary = Color(0xFF00899D)
    val CyanBright = Color(0xFF00C2D1)
    val CyanSoft = Color(0xFF6BE4F2)
    val CyanContainer = Color(0xFFD7F4F8)
    val CyanGlow = Color(0x3300C2D1)

    val DeepTeal = Color(0xFF083344)
    val InkSecondary = Color(0xFF3E6170)
    val InkMuted = Color(0xFF6E8E9B)

    val CanvasTop = Color(0xFFEAF7FB)
    val CanvasMid = Color(0xFFF3F9FC)
    val CanvasBottom = Color(0xFFEEF5FA)

    val GlassSurface = Color(0xCCFFFFFF)       // 80% frosted white
    val GlassSurfaceStrong = Color(0xEBFFFFFF) // 92% crisp glass
    val GlassBorder = Color(0xE6FFFFFF)        // Crisp specular rim
    val GlassHairline = Color(0x1F00899D)      // Subtle cyan rim

    val Success = Color(0xFF0D9488)
    val Warning = Color(0xFFD97706)
    val Danger = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEE2E2)
}

private val DayLightColors = lightColorScheme(
    primary = DayColors.CyanPrimary,
    onPrimary = Color.White,
    primaryContainer = DayColors.CyanContainer,
    onPrimaryContainer = DayColors.DeepTeal,
    secondary = Color(0xFF15697A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2F6),
    onSecondaryContainer = DayColors.DeepTeal,
    tertiary = DayColors.CyanBright,
    onTertiary = DayColors.DeepTeal,
    background = DayColors.CanvasMid,
    onBackground = DayColors.DeepTeal,
    surface = Color.White,
    onSurface = DayColors.DeepTeal,
    surfaceVariant = Color(0xFFE5F2F6),
    onSurfaceVariant = DayColors.InkSecondary,
    outline = Color(0xFFBBD7DF),
    outlineVariant = Color(0xFFD8EBEF),
    error = DayColors.Danger,
    onError = Color.White
)

private val DayTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.6).sp,
        color = DayColors.DeepTeal
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        color = DayColors.DeepTeal
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp,
        color = DayColors.DeepTeal
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = DayColors.DeepTeal
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = DayColors.DeepTeal
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = DayColors.InkSecondary
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = DayColors.DeepTeal
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = DayColors.InkMuted
    )
)

@Composable
fun DayscannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DayLightColors,
        typography = DayTypography,
        content = content
    )
}
