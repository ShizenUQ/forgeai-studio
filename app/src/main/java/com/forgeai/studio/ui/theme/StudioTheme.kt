package com.forgeai.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object StudioColors {
    val CanvasBg = Color(0xFF0D1117)
    val SurfaceCard = Color(0xFF161B22)
    val SurfaceElevated = Color(0xFF1E2530)
    val BorderHairline = Color(0xFF2B323D)
    val AccentBlue = Color(0xFF3B82F6)
    val AccentEmerald = Color(0xFF10B981)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRed = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF0F6FC)
    val TextMuted = Color(0xFF8B949E)
}

private val StudioDarkScheme = darkColorScheme(
    primary = StudioColors.AccentBlue,
    onPrimary = Color.White,
    secondary = StudioColors.AccentEmerald,
    onSecondary = Color.White,
    tertiary = StudioColors.AccentAmber,
    background = StudioColors.CanvasBg,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.SurfaceCard,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.SurfaceElevated,
    onSurfaceVariant = StudioColors.TextMuted,
    outline = StudioColors.BorderHairline,
    error = StudioColors.AccentRed,
    onError = Color.White
)

private val StudioTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
    )
)

@Composable
fun ForgeAIStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkScheme,
        typography = StudioTypography,
        content = content
    )
}
