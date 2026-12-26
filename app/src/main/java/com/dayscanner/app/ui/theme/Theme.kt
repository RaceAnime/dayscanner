package com.dayscanner.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DayColors {
    var isDark by mutableStateOf(false)

    val CyanPrimary: Color get() = if (isDark) Color(0xFF22D3EE) else Color(0xFF00899D)
    val CyanBright: Color get() = if (isDark) Color(0xFF06B6D4) else Color(0xFF00C2D1)
    val CyanSoft: Color get() = if (isDark) Color(0xFF155E75) else Color(0xFF6BE4F2)
    val CyanContainer: Color get() = if (isDark) Color(0xFF103442) else Color(0xFFD7F4F8)
    val CyanGlow: Color get() = if (isDark) Color(0x4022D3EE) else Color(0x3300C2D1)

    val DeepTeal: Color get() = if (isDark) Color(0xFFE6F4F8) else Color(0xFF083344)
    val InkSecondary: Color get() = if (isDark) Color(0xFFB1CBD6) else Color(0xFF3E6170)
    val InkMuted: Color get() = if (isDark) Color(0xFF7FA0AE) else Color(0xFF6E8E9B)

    val CanvasTop: Color get() = if (isDark) Color(0xFF071117) else Color(0xFFEAF7FB)
    val CanvasMid: Color get() = if (isDark) Color(0xFF0A171F) else Color(0xFFF3F9FC)
    val CanvasBottom: Color get() = if (isDark) Color(0xFF061017) else Color(0xFFEEF5FA)

    val GlassSurface: Color get() = if (isDark) Color(0xC210222D) else Color(0xCCFFFFFF)
    val GlassSurfaceStrong: Color get() = if (isDark) Color(0xE0132835) else Color(0xEBFFFFFF)
    val GlassBorder: Color get() = if (isDark) Color(0x3367E8F9) else Color(0xE6FFFFFF)
    val GlassHairline: Color get() = if (isDark) Color(0x2E22D3EE) else Color(0x1F00899D)

    val Success = Color(0xFF14B8A6)
    val Warning = Color(0xFFF59E0B)
    val Danger = Color(0xFFEF4444)
    val DangerSoft: Color get() = if (isDark) Color(0xFF3B1519) else Color(0xFFFEE2E2)
}

private val DayLightColors = lightColorScheme(
    primary = Color(0xFF00899D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F4F8),
    onPrimaryContainer = Color(0xFF083344),
    secondary = Color(0xFF15697A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2F6),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFF00C2D1),
    onTertiary = Color(0xFF083344),
    background = Color(0xFFF3F9FC),
    onBackground = Color(0xFF083344),
    surface = Color.White,
    onSurface = Color(0xFF083344),
    surfaceVariant = Color(0xFFE5F2F6),
    onSurfaceVariant = Color(0xFF3E6170),
    outline = Color(0xFFBBD7DF),
    outlineVariant = Color(0xFFD8EBEF),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val DayDarkColors = darkColorScheme(
    primary = Color(0xFF22D3EE),
    onPrimary = Color(0xFF04222B),
    primaryContainer = Color(0xFF103442),
    onPrimaryContainer = Color(0xFFE6F4F8),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF05212B),
    secondaryContainer = Color(0xFF12303D),
    onSecondaryContainer = Color(0xFFE6F4F8),
    tertiary = Color(0xFF06B6D4),
    onTertiary = Color(0xFF04222B),
    background = Color(0xFF0A171F),
    onBackground = Color(0xFFE6F4F8),
    surface = Color(0xFF10222D),
    onSurface = Color(0xFFE6F4F8),
    surfaceVariant = Color(0xFF162D3B),
    onSurfaceVariant = Color(0xFFB1CBD6),
    outline = Color(0xFF274757),
    outlineVariant = Color(0xFF1B3442),
    error = Color(0xFFF87171),
    onError = Color(0xFF2D0A0C)
)

@Composable
fun DayscannerTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    DayColors.isDark = darkTheme
    val ink = DayColors.DeepTeal
    val inkSec = DayColors.InkSecondary
    val inkMuted = DayColors.InkMuted
    val typo = Typography(
        displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp, color = ink),
        headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.4).sp, color = ink),
        titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp, color = ink),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp, color = ink),
        bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, color = ink),
        bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, color = inkSec),
        labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, color = ink),
        labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, color = inkMuted)
    )
    MaterialTheme(
        colorScheme = if (darkTheme) DayDarkColors else DayLightColors,
        typography = typo,
        content = content
    )
}
