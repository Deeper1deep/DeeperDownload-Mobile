package com.deeper.download.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.deeperApp

/** Deeper's own palette. Material's scheme is derived from it, but the extra roles (success, border…) live here. */
@Immutable
class DeeperColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val elevated: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val border: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val info: Color,
)

private val DarkPalette = DeeperColors(
    isDark = true,
    background = Color(0xFF080F1D),
    surface = Color(0xFF101B2D),
    surfaceVariant = Color(0xFF1D2D46),
    elevated = Color(0xFF17253B),
    primary = Color(0xFF168BFF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF12365E),
    onPrimaryContainer = Color(0xFFD6E7FF),
    secondary = Color(0xFF00D9D0),
    secondaryContainer = Color(0xFF0B3F45),
    textPrimary = Color(0xFFF4F7FC),
    textSecondary = Color(0xFFA7B5C9),
    textMuted = Color(0xFF718198),
    border = Color(0xFF263A57),
    success = Color(0xFF35CC91),
    warning = Color(0xFFF2B84B),
    error = Color(0xFFEF6874),
    info = Color(0xFF67B7F7),
)

private val LightPalette = DeeperColors(
    isDark = false,
    background = Color(0xFFF5F7FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEAF0F7),
    elevated = Color(0xFFFFFFFF),
    primary = Color(0xFF1769D2),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF0B3A75),
    secondary = Color(0xFF008F83),
    secondaryContainer = Color(0xFFD4F3EE),
    textPrimary = Color(0xFF142238),
    textSecondary = Color(0xFF58677D),
    textMuted = Color(0xFF8794A7),
    border = Color(0xFFDCE3ED),
    success = Color(0xFF168653),
    warning = Color(0xFFA66B00),
    error = Color(0xFFC63E48),
    info = Color(0xFF1769B8),
)

private val LocalDeeperColors = staticCompositionLocalOf { DarkPalette }

object Deeper {
    val colors: DeeperColors
        @Composable @ReadOnlyComposable get() = LocalDeeperColors.current
}

private val PlexArabic = FontFamily(
    Font(R.font.plex_arabic_regular, FontWeight.Normal),
    Font(R.font.plex_arabic_medium, FontWeight.Medium),
    Font(R.font.plex_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.plex_arabic_bold, FontWeight.Bold),
)

private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Arabic text uses IBM Plex Sans Arabic; every other language uses Inter. */
private fun typographyFor(arabic: Boolean): Typography {
    val family = if (arabic) PlexArabic else Inter
    fun style(size: Int, weight: FontWeight, line: Int) =
        TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp)
    return Typography(
        displaySmall = style(32, FontWeight.Bold, 40),
        headlineLarge = style(26, FontWeight.Bold, 34),
        headlineMedium = style(24, FontWeight.SemiBold, 32),
        titleLarge = style(20, FontWeight.SemiBold, 28),
        titleMedium = style(16, FontWeight.SemiBold, 24),
        titleSmall = style(14, FontWeight.SemiBold, 20),
        bodyLarge = style(16, FontWeight.Normal, 24),
        bodyMedium = style(14, FontWeight.Normal, 20),
        bodySmall = style(12, FontWeight.Normal, 18),
        labelLarge = style(14, FontWeight.Medium, 20),
        labelMedium = style(12, FontWeight.Medium, 16),
        labelSmall = style(11, FontWeight.Medium, 16),
    )
}

/** Sizes, speeds, percentages and times use Inter's fixed-width digits so changing numbers never shift the layout. */
val NumberStyle = TextStyle(fontFamily = Inter, fontFeatureSettings = "tnum")

private val DeeperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** [base] with its primary, secondary and info roles replaced by the [preset] accent for the current brightness. */
private fun DeeperColors.withAccent(preset: com.deeper.download.core.AccentPreset, dark: Boolean): DeeperColors =
    DeeperColors(
        isDark = isDark,
        background = background,
        surface = surface,
        surfaceVariant = surfaceVariant,
        elevated = elevated,
        primary = Color(if (dark) preset.primaryDark else preset.primaryLight),
        onPrimary = onPrimary,
        primaryContainer = Color(if (dark) preset.containerDark else preset.containerLight),
        onPrimaryContainer = Color(if (dark) preset.onContainerDark else preset.onContainerLight),
        secondary = Color(if (dark) preset.secondaryDark else preset.secondaryLight),
        secondaryContainer = Color(if (dark) preset.secondaryContainerDark else preset.secondaryContainerLight),
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        textMuted = textMuted,
        border = border,
        success = success,
        warning = warning,
        error = error,
        info = Color(if (dark) preset.infoDark else preset.infoLight),
    )

@Composable
fun DeeperTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings by context.deeperApp.settings.settings.collectAsState()
    val base = if (dark) DarkPalette else LightPalette
    val c = com.deeper.download.core.accentPreset(settings.accentId)?.let { base.withAccent(it, dark) } ?: base
    val language = LocalConfiguration.current.locales.get(0)?.language
    val arabic = language == "ar" || language == "fa" || language == "ur"
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.secondary, onSecondary = c.onPrimary,
            secondaryContainer = c.secondaryContainer, onSecondaryContainer = c.textPrimary,
            tertiary = c.info,
            background = c.background, onBackground = c.textPrimary,
            surface = c.surface, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceVariant, onSurfaceVariant = c.textSecondary,
            surfaceContainer = c.surface, surfaceContainerHigh = c.elevated, surfaceContainerHighest = c.elevated,
            outline = c.border, outlineVariant = c.border,
            error = c.error, onError = c.onPrimary,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.secondary, onSecondary = Color.White,
            secondaryContainer = c.secondaryContainer, onSecondaryContainer = c.textPrimary,
            tertiary = c.info,
            background = c.background, onBackground = c.textPrimary,
            surface = c.surface, onSurface = c.textPrimary,
            surfaceVariant = c.surfaceVariant, onSurfaceVariant = c.textSecondary,
            surfaceContainer = c.surface, surfaceContainerHigh = c.elevated, surfaceContainerHighest = c.surfaceVariant,
            outline = c.border, outlineVariant = c.border,
            error = c.error, onError = Color.White,
        )
    }
    CompositionLocalProvider(LocalDeeperColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = typographyFor(arabic), shapes = DeeperShapes, content = content)
    }
}

/** Brand gradient (primary to secondary) for hero panels, primary actions and progress. Follows the chosen accent. */
@Composable
@ReadOnlyComposable
fun brandBrush(angled: Boolean = true): androidx.compose.ui.graphics.Brush {
    val c = Deeper.colors
    return if (angled) androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.primary, c.secondary))
    else androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(c.primary, c.secondary))
}

/** Soft tinted surface for feature panels: a faint accent wash over the card colour, so panels read as raised without shadows. */
@Composable
@ReadOnlyComposable
fun heroBrush(): androidx.compose.ui.graphics.Brush {
    val c = Deeper.colors
    val a = if (c.isDark) 0.22f else 0.10f
    return androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(c.primary.copy(alpha = a).compositeOver(c.elevated), c.secondary.copy(alpha = a * 0.55f).compositeOver(c.surface)),
    )
}
