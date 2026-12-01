package com.deeper.download.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

object DeeperColors {
    val Background = Color(0xFF080C14)
    val Surface = Color(0xFF111826)
    val Elevated = Color(0xFF182234)
    val Primary = Color(0xFF38BDF8)
    val Secondary = Color(0xFF818CF8)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val Error = Color(0xFFF87171)
    val Outline = Color(0xFF263148)
}

private val DarkScheme = darkColorScheme(
    primary = DeeperColors.Primary,
    onPrimary = Color(0xFF04202E),
    secondary = DeeperColors.Secondary,
    onSecondary = Color(0xFF14163A),
    background = DeeperColors.Background,
    onBackground = DeeperColors.TextPrimary,
    surface = DeeperColors.Surface,
    onSurface = DeeperColors.TextPrimary,
    surfaceVariant = DeeperColors.Elevated,
    onSurfaceVariant = DeeperColors.TextSecondary,
    error = DeeperColors.Error,
    outline = DeeperColors.Outline,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0369A1),
    secondary = Color(0xFF4F46E5),
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE8EEF6),
    onSurfaceVariant = Color(0xFF475569),
    error = Color(0xFFB91C1C),
)

private val DeeperTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
)

private val DeeperShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun DeeperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        typography = DeeperTypography,
        shapes = DeeperShapes,
        content = content,
    )
}
